/*
 * Copyright 2026 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.packet.wire.player;

import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.ClientboundPlayerRotationPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerLook;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerRotation;
import de.jpx3.intave.packet.event.PacketEvent;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.Rotation;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

final class PlayerPositionWirePacketCodecsTest {
	@Test
	void clientboundRotationUsesAbsoluteAnglesUntilProtocol773AddsRelativeAxes() {
		ClientboundPlayerRotationPacket absolute = roundTrip(CLIENTBOUND, PacketType.Server.PLAYER_ROTATION, 772,
			buf -> buf.writeFloat(30).writeFloat(365));
		assertTrue(absolute.matchesReply(new Rotation(30, 5)));
		assertFalse(absolute.matchesReply(new Rotation(34, 5)));

		ClientboundPlayerRotationPacket relative = roundTrip(CLIENTBOUND, PacketType.Server.PLAYER_ROTATION, 773,
			buf -> buf.writeFloat(30).writeBoolean(true).writeFloat(365).writeBoolean(false));
		assertTrue(relative.matchesReply(new Rotation(34, 90)));
		assertFalse(relative.matchesReply(new Rotation(34, 5)));
	}

	@Test
	void playerLookAccessorsStayCleanUntilTheRotationIsReplaced() {
		for (int protocol : new int[]{47, 768}) {
			for (PacketType.Client type : new PacketType.Client[]{PacketType.Client.LOOK, PacketType.Client.POSITION_LOOK}) {
				MutablePlayerLook packet = roundTrip(SERVERBOUND, type, protocol, buf -> {
					if (type == PacketType.Client.POSITION_LOOK) buf.writeDouble(1).writeDouble(2).writeDouble(3);
					buf.writeFloat(35).writeFloat(-12).writeByte(1);
				});
				Rotation rotation = packet.rotation();
				assertEquals(new Rotation(35, -12), rotation);
				rotation.setPitch(8);
				assertEquals(35f, packet.yaw());
				assertEquals(-12f, packet.pitch());
				assertFalse(packet.couldHaveBeenMutated());

				packet.setRotation(rotation);
				assertEquals(8f, packet.pitch());
				assertTrue(packet.couldHaveBeenMutated());
			}
		}
	}

	@Test
	void mutablePlayerRotationEditsReachTheWire() {
		for (int protocol : new int[]{47, 768}) {
			for (PacketType.Client type : new PacketType.Client[]{PacketType.Client.LOOK, PacketType.Client.POSITION_LOOK}) {
				var packet = (Packet & MutablePlayerRotation) WirePackets.createPlayPacket(type, protocol);
				assertFalse(packet.couldHaveBeenMutated());
				Rotation live = packet.mutableRotation();
				assertTrue(packet.couldHaveBeenMutated());
				live.setPitch(-12);
				packet.setYaw(35);
				assertEquals(new Rotation(35, -12), live);
				packet.setPitch(8);
				assertEquals(new Rotation(35, 8), live);

				ByteBuf output = Unpooled.buffer();
				try {
					encodePayload(packet, output);
					MutablePlayerRotation decoded = (MutablePlayerRotation) decodePayload(packet.getClass(), output);
					assertEquals(new Rotation(35, 8), decoded.rotation());
				} finally {
					output.release();
				}
			}
		}
	}

	@Test
	void unsupportedFieldsCannotBeAddedToPacketsThatDoNotCarryThem() {
		assertNull(new PlayerPositionWirePacket.Protocol768().rotation());
		assertThrows(
				UnsupportedOperationException.class,
				() ->
						new PlayerPositionWirePacket.Protocol768()
								.setRotation(new de.jpx3.intave.share.Rotation(1, 2)));
	}

	@Test
	void decodedPositionsStayCleanUntilEditingIsRequested() {
		ByteBuf input = Unpooled.buffer(), output = Unpooled.buffer();
		try {
			encodePayload(new PlayerPositionWirePacket.Protocol768(new Position(1, 2, 3), 1), input);
			PlayerPositionWirePacket.Protocol768 packet = decodePayload(PlayerPositionWirePacket.Protocol768.class, input);
			PacketEvent event = new PacketReceiveEvent(null, packet);
			Position original = packet.position();
			assertTrue(original.isImmutable());
			assertEquals(new Position(1, 2, 3), original);
			assertTrue(packet.hasPosition());
			encodePayload(packet, output);
			assertFalse(event.dirty());

			Position editable = packet.mutablePosition();
			assertFalse(editable.isImmutable());
			assertNotSame(original, editable);
			assertSame(editable, packet.mutablePosition());
			assertTrue(event.dirty());
			editable.setX(9);
			assertEquals(1, original.getX());
			output.clear();
			encodePayload(packet, output);
			PlayerPositionWirePacket.Protocol768 decoded = decodePayload(PlayerPositionWirePacket.Protocol768.class, output);
			assertEquals(new Position(9, 2, 3), decoded.position());
			assertEquals(1, decoded.flags());
		} finally {
			input.release();
			output.release();
		}
	}

	@Test
	void mutablePositionsStayReadOnlyUntilExplicitlyRequestedForEditing() {
		Position position = Position.mutableOf(1, 2, 3);
		PlayerPositionWirePacket.Protocol768 packet = new PlayerPositionWirePacket.Protocol768(position, 0);
		assertFalse(packet.couldHaveBeenMutated());
		Position copy = packet.position();
		assertTrue(copy.isImmutable());
		assertEquals(position, copy);
		assertFalse(packet.couldHaveBeenMutated());
		assertSame(position, packet.mutablePosition());
		assertTrue(packet.couldHaveBeenMutated());
		packet.mutablePosition().setY(7);
		assertEquals(2, copy.getY());
		assertEquals(7, packet.position().getY());

		PlayerPositionWirePacket.Protocol768 replaced = new PlayerPositionWirePacket.Protocol768();
		replaced.setPosition(new Position(4, 5, 6));
		assertTrue(replaced.couldHaveBeenMutated(), "Replacing a position still changes the packet");
	}

	@Test
	void nullPositionStaysCleanAndIsNotCreatedForEditing() {
		PlayerPositionWirePacket.Protocol768 nullable = new PlayerPositionWirePacket.Protocol768(null, 0);
		assertNull(nullable.mutablePosition());
		assertFalse(nullable.couldHaveBeenMutated());
	}
}

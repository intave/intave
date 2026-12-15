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

package de.jpx3.intave.packet.wire;

import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.packet.PacketDirection;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerPositionPacket;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.EntityUseAction;
import de.jpx3.intave.share.PlayerAction;
import de.jpx3.intave.share.Position;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

final class Protocol5WirePacketTest {
	@Test
	void coversEveryTrackedPacketSharedWithOneEight() {
		for (PacketDirection direction : new PacketDirection[]{CLIENTBOUND, SERVERBOUND}) {
			for (PacketType type : registry(direction).packetIds(PLAY, 5).keySet()) {
				int id = registry(direction).idOf(PLAY, type, 47);
				if (!WirePackets.packetIdKnown(direction, PLAY, id, 47)) continue;
				assertSame(type, WirePackets.createPlayPacket(type, 5).type());
			}
		}
	}

	@Test
	void movementExposesFeetAndPreservesTheSeparateStanceOnEdits() {
		MutablePlayerPositionPacket move = roundTrip(SERVERBOUND, Client.POSITION, 5, out ->
			out.writeDouble(2).writeDouble(64).writeDouble(65.54).writeDouble(-10).writeBoolean(true));
		assertEquals(64, move.position().getY());
		assertTrue(move.onGround());
		move.setPosition(new Position(3, 70, 5));
		ByteBuf encoded = Unpooled.buffer();
		try {
			encodePayload(move, encoded);
			assertEquals(3, encoded.readDouble());
			assertEquals(70, encoded.readDouble());
			assertEquals(71.54, encoded.readDouble(), 1e-10);
			assertEquals(5, encoded.readDouble());
			assertTrue(encoded.readBoolean());
		} finally {
			encoded.release();
		}
		PlayerPositionLookPacket look = roundTrip(SERVERBOUND, Client.POSITION_LOOK, 5, out ->
			out.writeDouble(7).writeDouble(55).writeDouble(56.62).writeDouble(2).writeFloat(30).writeFloat(-20).writeBoolean(false));
		assertEquals(55, look.position().getY());
		assertEquals(30, look.rotation().yaw());
		PlayerTeleportPacket correction = roundTrip(CLIENTBOUND, Server.POSITION, 5, out ->
			out.writeDouble(7).writeDouble(55D + 1.62F).writeDouble(2).writeFloat(30).writeFloat(-20).writeBoolean(true));
		assertEquals(55, correction.position().getY());
		assertTrue(correction.flags().isEmpty());
		assertTrue(correction.snapshotTeleport(1).simulatedOnGround());
	}

	@Test
	void handlesFixedWidthIdentifiersAndOneBasedActions() {
		KeepAliveInPacket in = roundTrip(SERVERBOUND, Client.KEEP_ALIVE_IN, 5, out -> out.writeInt(-4321));
		KeepAliveOutPacket sent = roundTrip(CLIENTBOUND, Server.KEEP_ALIVE_OUT, 5, out -> out.writeInt(-4321));
		assertEquals(-4321L, in.id());
		assertEquals(sent.id(), in.id());
		PlayerActionPacket sprint = roundTrip(SERVERBOUND, Client.ENTITY_ACTION_IN, 5, out ->
			out.writeInt(360).writeByte(4).writeInt(0));
		assertEquals(PlayerAction.START_SPRINTING, sprint.playerAction());
		EntityUsePacket attack = roundTrip(SERVERBOUND, Client.USE_ENTITY, 5, out -> out.writeInt(360).writeByte(1));
		assertEquals(360, attack.entityId());
		assertEquals(EntityUseAction.ATTACK, attack.action());
		EntityUsePacket interact = roundTrip(SERVERBOUND, Client.USE_ENTITY, 5, out -> out.writeInt(360).writeByte(0));
		assertEquals(EntityUseAction.INTERACT, interact.action());
		roundTrip(SERVERBOUND, Client.ARM_ANIMATION, 5, out -> out.writeInt(360).writeByte(1));
		roundTrip(SERVERBOUND, Client.PLAYER_INPUT, 5, out -> out.writeFloat(-1).writeFloat(1).writeBoolean(false).writeBoolean(true));
		roundTrip(CLIENTBOUND, Server.ENTITY_VELOCITY, 5, out -> out.writeInt(360).writeShort(-5).writeShort(500).writeShort(1));
		roundTrip(CLIENTBOUND, Server.ENTITY_DESTROY, 5, out -> out.writeByte(2).writeInt(360).writeInt(92));
		roundTrip(CLIENTBOUND, Server.REL_ENTITY_MOVE, 5, out -> out.writeInt(360).writeByte(2).writeByte(-3).writeByte(4));
		roundTrip(CLIENTBOUND, Server.REL_ENTITY_MOVE_LOOK, 5, out -> out.writeInt(360).writeByte(2).writeByte(-3).writeByte(4).writeShort(3));
		roundTrip(CLIENTBOUND, Server.ENTITY_LOOK, 5, out -> out.writeInt(360).writeShort(3));
		roundTrip(CLIENTBOUND, Server.ENTITY_TELEPORT, 5, out -> out.writeInt(360).writeInt(-64).writeInt(96).writeInt(0).writeShort(3));
		roundTrip(CLIENTBOUND, Server.UPDATE_HEALTH, 5, out -> out.writeFloat(12).writeShort(20).writeFloat(4));
		roundTrip(CLIENTBOUND, Server.EXPERIENCE, 5, out -> out.writeFloat(0.5F).writeShort(20).writeShort(300));
	}

	@Test
	void unpacksLegacyPositionsAndStateNibbles() {
		BlockDigPacket dig = roundTrip(SERVERBOUND, Client.BLOCK_DIG, 5, out ->
			out.writeByte(0).writeInt(-5).writeByte(250).writeInt(35).writeByte(1));
		assertEquals(new BlockPosition(-5, 250, 35), dig.blockPosition());
		BlockDigPacket noFace = roundTrip(SERVERBOUND, Client.BLOCK_DIG, 5, out ->
			out.writeByte(5).writeInt(0).writeByte(0).writeInt(0).writeByte(255));
		assertEquals(de.jpx3.intave.share.Direction.DOWN, noFace.direction());
		roundTrip(SERVERBOUND, Client.USE_ITEM_ON, 5, out ->
			out.writeInt(-1).writeByte(255).writeInt(-1).writeByte(255).writeShort(-1).writeZero(3));
		SingleBlockChangePacket block = roundTrip(CLIENTBOUND, Server.BLOCK_CHANGE, 5, out ->
			out.writeInt(-5).writeByte(250).writeInt(35).writeByte(35).writeByte(10));
		MultiBlockChangePacket multi = roundTrip(CLIENTBOUND, Server.MULTI_BLOCK_CHANGE, 5, out ->
			out.writeInt(-1).writeInt(2).writeShort(1).writeInt(4).writeShort(0xb3fa).writeShort(35 << 4 | 10));
		assertEquals(dig.blockPosition(), multi.blockUpdates().get(0).position());
		assertEquals(35 << 4 | 10, block.blockUpdates().get(0).stateId());
		assertEquals(35 << 4 | 10, multi.blockUpdates().get(0).stateId());
	}

	@Test
	void readsUnprefixedBrandInsideLengthPrefixedPluginMessage() {
		PayloadInPacket payload = roundTrip(SERVERBOUND, Client.CUSTOM_PAYLOAD_IN, 5, out -> {
			VARINT_STRING.encode(out, "MC|Brand");
			out.writeShort(7).writeBytes("vanilla".getBytes(StandardCharsets.UTF_8));
		});
		assertEquals("vanilla", payload.clientBrand().orElseThrow());
		roundTrip(SERVERBOUND, Client.SETTINGS, 5, out -> {
			VARINT_STRING.encode(out, "en_US");
			out.writeByte(8).writeByte(0).writeBoolean(true).writeByte(2).writeBoolean(true);
		});
		roundTrip(SERVERBOUND, Client.TAB_COMPLETE_IN, 5, out -> VARINT_STRING.encode(out, "/help"));
		roundTrip(CLIENTBOUND, Server.CHAT_OUT, 5, out -> VARINT_STRING.encode(out, "{\"text\":\"Hi\"}"));
		roundTrip(CLIENTBOUND, Server.PLAYER_INFO, 5, out -> {
			VARINT_STRING.encode(out, "Alex");
			out.writeBoolean(true).writeShort(73);
		});
	}

	@Test
	void rejectsBrokenCompressedData() {
		ByteBuf item = Unpooled.buffer();
		ByteBuf chunk = Unpooled.buffer();
		try {
			item.writeShort(1).writeByte(1).writeShort(0).writeShort(4).writeInt(42);
			assertThrows(IllegalArgumentException.class, () -> ItemStack.codecFor(5).decode(item));
			assertEquals(0, item.readerIndex());
			chunk.writeByte(0x21).writeInt(1).writeInt(-1).writeBoolean(true).writeShort(1).writeShort(0).writeInt(2).writeShort(0);
			assertThrows(IllegalArgumentException.class, () -> WirePackets.decodePacket(CLIENTBOUND, PLAY, 5, chunk));
		} finally {
			item.release();
			chunk.release();
		}
	}
}

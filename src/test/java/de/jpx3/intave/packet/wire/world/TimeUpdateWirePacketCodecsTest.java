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

package de.jpx3.intave.packet.wire.world;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.ClockUpdatePacket;
import de.jpx3.intave.packet.wire.WirePackets;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.*;

final class TimeUpdateWirePacketCodecsTest {
	@Test
	void decodesSignedDayTimeAndExplicitTicking() {
		TimeUpdateWirePacket.Base legacy =
				roundTrip(CLIENTBOUND, PacketType.Server.UPDATE_TIME, 767, b -> b.writeLong(42).writeLong(-6000));
		assertEquals(6000L, legacy.dayTime());
		assertFalse(legacy.ticking());
		TimeUpdateWirePacket.Base modern =
				roundTrip(
						CLIENTBOUND,
						PacketType.Server.UPDATE_TIME,
						774,
						b -> b.writeLong(42).writeLong(6000).writeBoolean(false));
		assertEquals(6000L, modern.dayTime());
		assertFalse(modern.ticking());
	}

	@Test
	void roundTripsRegistryClockDeltasOnEverySupported26xProtocol() {
		for (int protocol : new int[]{775, 776, 777}) {
			ClockUpdatePacket update = roundTrip(CLIENTBOUND, PacketType.Server.UPDATE_TIME, protocol, output -> {
				output.writeLong(42).writeByte(2);
				ByteBufStreamCodecs.VARINT.encode(output, 300);
				ByteBufStreamCodecs.VARLONG.encode(output, -500L);
				output.writeFloat(0.75F).writeFloat(-0.5F);
				output.writeByte(0);
				ByteBufStreamCodecs.VARLONG.encode(output, Long.MAX_VALUE);
				output.writeFloat(0.25F).writeFloat(0);
			});
			assertEquals(42, update.gameTime());
			assertEquals(2, update.clocks().size());
			assertEquals(-500L, update.clocks().get(300).totalTicks());
			assertEquals(0.75F, update.clocks().get(300).partialTick());
			assertEquals(-0.5F, update.clocks().get(300).rate());
			assertEquals(Long.MAX_VALUE, update.clocks().get(0).totalTicks());
			assertThrows(UnsupportedOperationException.class, () -> update.clocks().clear());
			ClockUpdatePacket empty = roundTrip(CLIENTBOUND, PacketType.Server.UPDATE_TIME, protocol,
				output -> output.writeLong(100).writeByte(0));
			assertTrue(empty.clocks().isEmpty());
		}
	}

	@Test
	void timeFieldsCanBeMutatedWithoutRecordingTypes() {
		for (int protocol : new int[] {767, 768}) {
			TimeUpdateWirePacket.Base packet =
					WirePackets.createPlayPacket(CLIENTBOUND, PacketType.Server.UPDATE_TIME, protocol);
			packet.setGameTime(42);
			packet.setDayTime(6000);
			packet.setTicking(false);
			ByteBuf output = Unpooled.buffer();
			try {
				WirePackets.encodePacket(
						CLIENTBOUND, PLAY, PacketType.Server.UPDATE_TIME, protocol, packet, output);
				ByteBufStreamCodecs.VARINT.decode(output);
				assertEquals(42, output.readLong());
				assertEquals(protocol < 768 ? -6000 : 6000, output.readLong());
				if (protocol >= 768) assertFalse(output.readBoolean());
				assertFalse(output.isReadable());
			} finally {
				output.release();
			}
		}
	}

	@Test
	void legacyTimeRetainsTheFrozenZeroSentinel() {
		TimeUpdateWirePacket.Base packet = new TimeUpdateWirePacket.Protocol47();
		packet.setDayTime(0);
		packet.setTicking(false);
		ByteBuf output = Unpooled.buffer();
		try {
			WirePackets.encodePacket(CLIENTBOUND, PLAY, PacketType.Server.UPDATE_TIME, 767, packet, output);
			ByteBuf payload = output.duplicate();
			ByteBufStreamCodecs.VARINT.decode(payload);
			payload.readLong();
			assertEquals(-1L, payload.readLong());
			TimeUpdateWirePacket.Base decoded = WirePackets.decodePacket(CLIENTBOUND, PLAY, 767, output);
			assertEquals(1L, decoded.dayTime());
			assertFalse(decoded.ticking());
			assertThrows(IllegalArgumentException.class, () -> packet.setDayTime(-1));
		} finally {
			output.release();
		}
	}
}

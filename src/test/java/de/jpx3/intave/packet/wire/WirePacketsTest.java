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

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.HandshakePacket;
import de.jpx3.intave.packet.contract.immutable.KeepAliveOutPacket;
import de.jpx3.intave.packet.wire.connection.HandshakeWirePacket;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static de.jpx3.intave.packet.ConnectionState.HANDSHAKING;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static org.junit.jupiter.api.Assertions.*;

final class WirePacketsTest {
	private final List<String> warnings = new ArrayList<>();

	@BeforeEach
	void installWarningSink() {
		warnings.clear();
		WirePackets.resetLeftoverWarningsForTest();
		WirePackets.leftoverWarningSink = warnings::add;
	}

	@AfterEach
	void clearWarningSink() {
		WirePackets.leftoverWarningSink = null;
		WirePackets.resetLeftoverWarningsForTest();
	}

	@Test
	void exactPayloadEmitsNoLeftoverWarning() {
		int id = WirePacketTestSupport.registry(CLIENTBOUND).idOf(PLAY, PacketType.Server.KEEP_ALIVE_OUT, 777);
		ByteBuf input = Unpooled.buffer();
		try {
			ByteBufStreamCodecs.VARINT.encode(input, id);
			input.writeLong(123456789L);
			KeepAliveOutPacket decoded = WirePackets.decodePacket(CLIENTBOUND, PLAY, 777, input);
			assertNotNull(decoded);
			assertEquals(123456789L, decoded.id());
			assertTrue(warnings.isEmpty());
		} finally {
			input.release();
		}
	}

	@Test
	void leftoverBytesWarnOncePerPacketAndProtocol() {
		int id777 = WirePacketTestSupport.registry(CLIENTBOUND).idOf(PLAY, PacketType.Server.KEEP_ALIVE_OUT, 777);
		int id778 = WirePacketTestSupport.registry(CLIENTBOUND).idOf(PLAY, PacketType.Server.KEEP_ALIVE_OUT, 778);
		ByteBuf first = Unpooled.buffer();
		ByteBuf second = Unpooled.buffer();
		ByteBuf otherProtocol = Unpooled.buffer();
		try {
			ByteBufStreamCodecs.VARINT.encode(first, id777);
			first.writeLong(42L).writeBytes(new byte[] {1, 2, 3});
			KeepAliveOutPacket decodedFirst = WirePackets.decodePacket(CLIENTBOUND, PLAY, 777, first);
			assertNotNull(decodedFirst);
			assertEquals(42L, decodedFirst.id());
			assertEquals(0, first.readerIndex());

			ByteBufStreamCodecs.VARINT.encode(second, id777);
			second.writeLong(99L).writeBytes(new byte[] {4, 5, 6});
			KeepAliveOutPacket decodedSecond = WirePackets.decodePacket(CLIENTBOUND, PLAY, 777, second);
			assertNotNull(decodedSecond);
			assertEquals(99L, decodedSecond.id());

			assertEquals(1, warnings.size());
			String warning = warnings.get(0);
			assertTrue(warning.contains(PacketType.Server.KEEP_ALIVE_OUT.registryName()), warning);
			assertTrue(warning.contains("protocol=777"), warning);
			assertTrue(warning.contains("3 leftover byte(s)"), warning);
			assertTrue(warning.contains("11 payload byte(s)"), warning);

			ByteBufStreamCodecs.VARINT.encode(otherProtocol, id778);
			otherProtocol.writeLong(7L).writeByte(0x7f);
			assertNotNull(WirePackets.decodePacket(CLIENTBOUND, PLAY, 778, otherProtocol));
			assertEquals(2, warnings.size());
			assertTrue(warnings.get(1).contains("protocol=778"), warnings.get(1));
			assertTrue(warnings.get(1).contains("1 leftover byte(s)"), warnings.get(1));
		} finally {
			first.release();
			second.release();
			otherProtocol.release();
		}
	}

	@Test
	void versionIndependentHandshakeDecodeWarnsOnLeftoverBytes() {
		ByteBuf input = Unpooled.buffer();
		try {
			WirePackets.encodePacket(
				HANDSHAKING,
				new HandshakeWirePacket(778, "localhost", 25565, ConnectionState.LOGIN),
				47,
				input);
			input.writeBytes(new byte[] {0x11, 0x22});
			HandshakePacket handshake = WirePackets.createPacket(SERVERBOUND, HANDSHAKING, input);
			assertNotNull(handshake);
			assertEquals(778, handshake.protocolVersion());
			assertEquals(0, input.readerIndex());
			assertEquals(1, warnings.size());
			assertTrue(warnings.get(0).contains("2 leftover byte(s)"), warnings.get(0));
		} finally {
			input.release();
		}
	}
}

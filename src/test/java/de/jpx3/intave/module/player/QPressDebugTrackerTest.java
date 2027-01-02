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

package de.jpx3.intave.module.player;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.PacketDirection;
import de.jpx3.intave.packet.contract.immutable.EntityVelocityPacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.Motion;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class QPressDebugTrackerTest {
	@Test
	void debugVelocityUsesThePlayersYawAndPitch() {
		Location location = new Location(null, 10, 64, -20, 30, -30);
		Motion direction = QPressDebugTracker.lookDirection(location);
		assertEquals(-Math.sqrt(3) / 4, direction.motionX(), 1e-12);
		assertEquals(0.5, direction.motionY(), 1e-12);
		assertEquals(0.75, direction.motionZ(), 1e-12);
	}

	@Test
	void legacyDebugVelocityUsesTheCodecClampAndTruncation() {
		for (int protocol : new int[]{47, 754, 772}) {
			ByteBuf encoded = Unpooled.buffer();
			try {
				WirePackets.encodePacket(ConnectionState.PLAY, QPressDebugTracker.velocityPacket(protocol, 321, new Motion(8, -8, -0.12349)), protocol, encoded);
				ByteBufStreamCodecs.VARINT.decode(encoded);
				assertEquals(321, ByteBufStreamCodecs.VARINT.decode(encoded));
				assertEquals(31200, encoded.readShort());
				assertEquals(-31200, encoded.readShort());
				assertEquals(-987, encoded.readShort());
				assertFalse(encoded.isReadable());
			} finally {
				encoded.release();
			}
		}
	}

	@Test
	void modernDebugVelocityExceedsTheLegacyShortLimit() {
		for (int protocol : new int[]{773, 777}) {
			ByteBuf encoded = Unpooled.buffer();
			try {
				WirePackets.encodePacket(ConnectionState.PLAY, QPressDebugTracker.velocityPacket(protocol, 321, new Motion(8, 0.4, -8)), protocol, encoded);
				EntityVelocityPacket packet = WirePackets.decodePacket(PacketDirection.CLIENTBOUND, ConnectionState.PLAY, protocol, encoded);
				assertEquals(321, packet.entityId());
				Motion motion = packet.copyMotion();
				assertEquals(8, motion.motionX(), 0.001);
				assertEquals(0.4, motion.motionY(), 0.001);
				assertEquals(-8, motion.motionZ(), 0.001);
			} finally {
				encoded.release();
			}
		}
	}
}

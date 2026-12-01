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

package de.jpx3.intave.packet.wire.entity;

import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.mutable.MutableEntityVelocityPacket;
import de.jpx3.intave.share.Motion;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.encodePayload;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.*;

final class EntityVelocityWirePacketCodecsTest {
	@Test
	void velocityPreservesQuantizedValuesWithoutRoundingThemAgain() {
		EntityVelocityWirePacket.Base packet =
				roundTrip(
						CLIENTBOUND,
						PacketType.Server.ENTITY_VELOCITY,
						772,
						b ->
								b.writeByte(42)
										.writeShort(2949)
										.writeShort(-2949)
										.writeShort(Short.MIN_VALUE));
		assertEquals(2949 / 8000.0, packet.motion().motionX);
		assertEquals(-2949 / 8000.0, packet.motion().motionY);
		EntityVelocityWirePacket.Base zero =
				roundTrip(CLIENTBOUND, PacketType.Server.ENTITY_VELOCITY, 773, b -> b.writeByte(42).writeByte(0));
		assertEquals(0, zero.motion().motionX);
	}

	@Test
	void exposedMotionMarksPossibleChanges() {
		Motion motion = new Motion(1, 2, 3);
		EntityVelocityWirePacket.Protocol773 velocity = new EntityVelocityWirePacket.Protocol773(12, motion);
		velocity.motionSnapshot().setMotionX(8);
		assertFalse(velocity.couldHaveBeenMutated());
		Motion exposed = velocity.motion();
		assertEquals(1, exposed.motionX);
		assertTrue(velocity.couldHaveBeenMutated());
		exposed.motionX = 5;
		assertEquals(5, velocity.motion().motionX);
	}

	@Test
	void snapshotReflectsWirePrecisionAfterHorizontalScaling() {
		for (int protocol : new int[]{772, 773}) {
			MutableEntityVelocityPacket packet = roundTrip(CLIENTBOUND, PacketType.Server.ENTITY_VELOCITY, protocol, out -> {
				out.writeByte(42);
				if (protocol == 772) out.writeShort(28000).writeShort(Short.MIN_VALUE).writeShort(-2949);
				else Motion.LOW_PRECISION_STREAM_CODEC.encode(out, new Motion(3.5, -0.369, -0.875));
			});
			packet.motion().multiplyXZByFactor(1.6);
			MutableEntityVelocityPacket decoded = roundTrip(CLIENTBOUND, PacketType.Server.ENTITY_VELOCITY, protocol,
				out -> encodePayload(packet, out));
			Motion snapshot = packet.motionSnapshot();
			assertEquals(decoded.motion(), snapshot);
			assertNotEquals(packet.motion(), snapshot);
			if (protocol == 772) {
				assertEquals(3.9, snapshot.motionX());
				assertEquals(Short.MIN_VALUE / 8000.0, snapshot.motionY());
			}
		}
	}
}

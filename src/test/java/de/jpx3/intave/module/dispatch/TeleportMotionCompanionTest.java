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

package de.jpx3.intave.module.dispatch;

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.immutable.MotionUpdate;
import de.jpx3.intave.packet.contract.immutable.PlayerTeleportPacket;
import de.jpx3.intave.packet.contract.mutable.MutableExplosionPacket;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.PositionMoveRotation;
import de.jpx3.intave.share.Relative;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TeleportMotionCompanionTest {
	@Test
	void companionsUseClientWireFormatsWithoutSharingTeleportMotion() throws Exception {
		try (var feedback = new NativeFeedbackTestSupport()) {
			MinecraftVersion.setCurrent(new MinecraftVersion("1.20.4"));
			for (int protocol : new int[]{47, 755, 761, 765, 766, 767, 768, 773, 776, 777}) {
				verifyTeleport(protocol, Motion.newEmpty(), false);
				verifyTeleport(protocol, new Motion(0.125, -0.25, 0.5), false);
				verifyTeleport(protocol, new Motion(0.125, -0.25, 0.5), true);
			}
		}
	}

	private void verifyTeleport(int protocol, Motion motion, boolean additive) throws Exception {
		try (var client = new NativeTeleportFeedbackTest.Client(protocol)) {
			var target = PositionMoveRotation.withoutRotation(new Position(1, 64, 2), motion);
			var flags = additive ? EnumSet.of(Relative.DELTA_Y) : EnumSet.noneOf(Relative.class);
			client.controller.teleport(client.user, target, flags);

			client.read(client.feedbackType);
			PlayerTeleportPacket position = client.read(Server.POSITION);
			assertEquals(target.position(), position.position());
			if (protocol >= 768) {
				assertEquals(motion, position.motion());
			} else if (!motion.isZero()) {
				MotionUpdate companion = client.read(additive ? Server.EXPLOSION : Server.ENTITY_VELOCITY);
				assertEquals(motion, companion.motion());
				if (additive) {
					assertEquals(-1.0E9, ((MutableExplosionPacket) companion).y());
					assertEquals(0, ((MutableExplosionPacket) companion).power());
				}
			}
			client.read(client.feedbackType);
			assertNull(client.channel.readOutbound());
			Motion expected = motion.copy();
			motion.setMotionY(99);
			assertEquals(expected, client.pending().change().motion());
		}
	}
}

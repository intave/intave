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

package de.jpx3.intave.check.world.placementanalysis;

import de.jpx3.intave.check.PlayerCheckPart;
import de.jpx3.intave.check.world.PlacementAnalysis;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.packet.contract.immutable.BlockInteractionPacket;
import de.jpx3.intave.packet.contract.immutable.OncePerTick;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;

import static de.jpx3.intave.check.movement.physics.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.packet.ListenerPriority.NORMAL;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;

public final class Constraint extends PlayerCheckPart<PlacementAnalysis> {
	private int backwardsStreak;
	private int lastBlockClicks;
	private int blockClicks;
	private int tickCount;

	public Constraint(User user, PlacementAnalysis parentCheck) {
		super(user, parentCheck);
	}

	@OnReceive(stage = AFTER, priority = NORMAL)
	public void clientTickUpdate(User user, OncePerTick packet) {
		if (!user.meta().movement().countsAsClientTick(packet)) {
			return;
		}
		MovementMetadata movement = user.meta().movement();

		if (movement.ticksPast(TELEPORT) == 0) {
			return;
		}

		int forward = movement.keyForward;
		int strafe = movement.keyStrafe;
//    player.sendMessage(resolveKeysFromInput(forward, strafe) + " ("+backwardsStreak+") " + movement.rotationYaw + " " + movement.rotationPitch);

		if (forward == -1 && strafe == 0) {
			backwardsStreak++;
		} else {
			if (forward == 0 && strafe == 0) {
				backwardsStreak -= 4;
				backwardsStreak = Math.max(0, backwardsStreak);
			} else {
				backwardsStreak = 0;
			}
		}

		tickCount++;

		if (tickCount > 20) {
			tickCount = 0;
			lastBlockClicks = blockClicks;
			blockClicks = 0;
		}

		boolean bad = lastBlockClicks < 10 && blockClicks < 10 && backwardsStreak > 30;
		if (bad) {

		}
//    player.sendMessage((bad ? ChatColor.RED : ChatColor.GRAY) + "bs" + backwardsStreak + " lbc" + lastBlockClicks + " bc" + blockClicks);
	}

	@OnReceive(priority = EARLY, stage = BEFORE)
	public void rightClick(BlockInteractionPacket packet) {
		if (packet.direction() == null) {
			blockClicks++;
		}
	}

	private static String resolveKeysFromInput(int forward, int strafe) {
		String key = "";
		if (forward == 1) {
			key += "W";
		} else if (forward == -1) {
			key += "S";
		}
		if (strafe == 1) {
			key += "A";
		} else if (strafe == -1) {
			key += "D";
		}
		return key;
	}

}

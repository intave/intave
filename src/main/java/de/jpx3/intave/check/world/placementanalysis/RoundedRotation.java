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
import de.jpx3.intave.check.movement.physics.environment.SimulationEnvironment;
import de.jpx3.intave.check.world.PlacementAnalysis;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.packet.contract.immutable.PlayerMovePacket;
import de.jpx3.intave.user.MessageChannelSubscriptions;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.entity.Player;

import static de.jpx3.intave.check.movement.physics.environment.MoveMetric.BLOCK_PLACEMENT;
import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.packet.ListenerStage.AFTER;

public final class RoundedRotation extends PlayerCheckPart<PlacementAnalysis> {
	private final static int MIN_ACTIVATION_DATA = 100;
	private int indexNotBuilding;
	private final int[] zerosNotBuilding = new int[60];
	private int indexBuilding;
	private final int[] zerosBuilding = new int[10];
	private int lastCheckedBuildingIndex;

	public RoundedRotation(User user, PlacementAnalysis parentCheck) {
		super(user, parentCheck);
	}

	@OnReceive(stage = AFTER, priority = EARLY)
	public void receiveMovement(User user, PlayerMovePacket packet) {
		if (user.meta().movement().ignoresMovement(packet) || packet.isVehicleMove() || !packet.hasRotation()) {
			return;
		}

		SimulationEnvironment movement = user.meta().movement();

		float rotationPitch = movement.rotationPitch();
		int firstZero = firstZeroInDecimal(rotationPitch);

		boolean recentlyPlaced = movement.ticksPast(BLOCK_PLACEMENT) < 20;
		int[] destination = recentlyPlaced ? zerosBuilding : zerosNotBuilding;
		int index = recentlyPlaced ? indexBuilding++ : indexNotBuilding++;

		destination[index % destination.length] = firstZero;

		boolean activated = indexBuilding > MIN_ACTIVATION_DATA
			&& indexNotBuilding > MIN_ACTIVATION_DATA;

		if (!activated) {
			return;
		}

		if (Math.abs(lastCheckedBuildingIndex - indexBuilding) > 20) {
			int avgBuilding = averageOf(zerosBuilding);
			int avgNotBuilding = averageOf(zerosNotBuilding);

			if (avgNotBuilding <= 3 && avgBuilding >= 6) {
//        String format = "[Intave] %s has sus 0 in rots [notBuilding: %s, building: %s]";
//        sendDebug(String.format(format, player.getName(), avgNotBuilding, avgBuilding));
			}

			lastCheckedBuildingIndex = indexBuilding;
		}
	}

	private void sendDebug(String message) {
		for (Player debugReceiver : MessageChannelSubscriptions.debugReceivers()) {
			UserRepository.userOf(debugReceiver).sendMessage(message);
		}
	}

	private static int averageOf(int[] ints) {
		int count = 0;
		for (int i : ints) {
			count += i;
		}
		return count / ints.length;
	}

	private int firstZeroInDecimal(float value) {
		int index = String.valueOf((int) ((value % 1) * 100000 + 0.5)).indexOf('0');
		return index == -1 ? 8 : index;
	}

}

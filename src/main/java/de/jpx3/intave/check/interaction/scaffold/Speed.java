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

package de.jpx3.intave.check.interaction.scaffold;

import de.jpx3.intave.check.PlayerCheckPart;
import de.jpx3.intave.check.interaction.Scaffold;
import de.jpx3.intave.gc.GarbageCollector;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.module.violation.ViolationContext;
import de.jpx3.intave.packet.contract.immutable.ItemUseRequest;
import de.jpx3.intave.user.User;
import de.jpx3.intave.player.effect.Effects;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.meta.MovementMetadata;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockPlaceEvent;

import java.util.ArrayList;
import java.util.List;

import static de.jpx3.intave.check.interaction.Scaffold.COMMON_FLAG_MESSAGE_KEY;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;

//@Reserved
public final class Speed extends PlayerCheckPart<Scaffold> {
	private static final int CHECK_LENGTH = 8;
	private static final int DIRECTION_EVAL_LENGTH = 5;

	private final List<Long> placementSpeedHistory = GarbageCollector.watch(new ArrayList<>());
	private final PlacementHistory placementHistory = new PlacementHistory(DIRECTION_EVAL_LENGTH);
	private long lastPlacement;
	private long lastHardFaultClick;

	public Speed(User user, Scaffold parentCheck) {
		super(user, parentCheck);
	}

	@OnReceive(stage = BEFORE)
	public void receivePlacementPacket(ItemUseRequest packet) {
		if (packet.hasBlockPosition() && packet.isDirectItemUseRequest()) {
			lastHardFaultClick = System.currentTimeMillis();
		}
	}

	@BukkitEventSubscription
	public void blockPlacement(BlockPlaceEvent place) {
		Player player = place.getPlayer();
		User user = userOf(player);
		MovementMetadata movementData = user.meta().movement();
		Effects potions = user.meta().abilities().potions();

		Block block = place.getBlockPlaced();
		Block blockAgainst = place.getBlockAgainst();

		if (parentCheck().isBridgingPlacement(block, player)) {
			List<Long> placementSpeedHistory = this.placementSpeedHistory;

			if (placementSpeedHistory.size() >= CHECK_LENGTH) {
				placementSpeedHistory.remove(0);
			}

			if (block.getY() == blockAgainst.getY()) {
				placementSpeedHistory.add(System.currentTimeMillis() - lastPlacement);
				lastPlacement = System.currentTimeMillis();
			} else {
				placementSpeedHistory.add(System.currentTimeMillis() - lastPlacement + 1000);
			}

			if (placementSpeedHistory.size() >= CHECK_LENGTH) {
				double average = placementSpeedHistory.stream().mapToDouble(value -> value).average().orElse(500);
				boolean inOneLine = placementHistory.isStraight(2);

				boolean noSneaking = System.currentTimeMillis() - movementData.lastTimeSneaking > 8000;
				boolean recentJump = System.currentTimeMillis() - movementData.lastTimeJumped < 750;
				float yawToNextNinetyDeg = Math.abs(user.meta().movement().rotationYaw()) % 90;
				boolean ninetyDegreeAngle = yawToNextNinetyDeg < 10 || yawToNextNinetyDeg > 80;

				double minAverage;

				if (inOneLine) {
					if (recentJump) {
						minAverage = 300;
					} else if (ninetyDegreeAngle) {
						minAverage = noSneaking ? 500 : 350;
					} else {
						minAverage = noSneaking ? 350 : 200;
					}
				} else {
					minAverage = ninetyDegreeAngle || noSneaking ? 300 : 150;
				}

				int speedAmplifier = potions.speed().level();
				minAverage /= 0.15 * speedAmplifier * speedAmplifier + 1;

//        player.sendMessage(average + "/" + minAverage + " " + noHardFault + "hf " + ninetyDegreeAngle + "90 " + noSneaking + "ns " + recentJump + "rj " + inOneLine + "il");
				if (average < minAverage) {
					Violation violation = Violation.builderFor(Scaffold.class)
						.forPlayer(player).withDefaultThreshold()
						.withTranslatedMessage(COMMON_FLAG_MESSAGE_KEY)
						.withDetails(((int) average / 50) + " t/b, limit at " + ((int) minAverage / 50) + " t/b")
						.appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
						.withVL(average > 400 ? 3 : average < 300 ? 5 : 4).build();

					ViolationContext violationContext = Modules.violationProcessor().processViolation(violation);
					if (violationContext.violationLevelAfter() > 20) {
						//dmc1
						parentCheck().applyPlacementAnalysisDamageCancel(user, "1");
					}
				}
			}
		}

		if (!place.isCancelled()) {
			placementHistory.add(new BlockPosition(block.getX(), block.getY(), block.getZ()));
		}
	}
}

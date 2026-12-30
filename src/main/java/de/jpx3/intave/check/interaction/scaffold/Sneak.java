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
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.module.violation.ViolationContext;
import de.jpx3.intave.player.effect.Effects;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MetadataBundle;
import de.jpx3.intave.user.meta.MovementMetadata;
import org.bukkit.event.block.BlockPlaceEvent;

import java.util.ArrayList;
import java.util.List;

import static de.jpx3.intave.check.interaction.Scaffold.COMMON_FLAG_MESSAGE_KEY;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES;

public final class Sneak extends PlayerCheckPart<Scaffold> {
	private static final int CHECK_LENGTH = 24;

	private final List<Long> placementSpeedHistory = GarbageCollector.watch(new ArrayList<>());
	private final PlacementHistory placementHistory = new PlacementHistory(CHECK_LENGTH);
	private long lastPlacement;

	public Sneak(User user, Scaffold parentCheck) {
		super(user, parentCheck);
	}

	@BukkitEventSubscription
	public void blockPlacement(BlockPlaceEvent place) {
		User user = owningUser();
		BlockPosition block = new BlockPosition(place.getBlockPlaced().getLocation());
		int againstY = place.getBlockAgainst().getY();
		boolean cancelled = place.isCancelled();
		long placedAt = System.currentTimeMillis();
		user.world().runOnEventLoopIfEpochMatches(user.world().epoch(), () -> analyzePlacement(block, againstY, cancelled, placedAt));
	}

	private void analyzePlacement(BlockPosition block, int againstY, boolean cancelled, long placedAt) {
		User user = owningUser();
		MetadataBundle metadata = user.meta();
		MovementMetadata movementData = metadata.movement();
		Effects potions = metadata.abilities().potions();
		if (parentCheck().isBridgingPlacement(block, user)) {
			List<Long> placementSpeedHistory = this.placementSpeedHistory;
			if (placementSpeedHistory.size() >= CHECK_LENGTH) {
				placementSpeedHistory.remove(0);
			}
			if (block.getY() == againstY) {
				placementSpeedHistory.add(placedAt - lastPlacement);
				lastPlacement = placedAt;
			} else {
				placementSpeedHistory.add(placedAt - lastPlacement + 1000);
			}
			if (placementSpeedHistory.size() >= CHECK_LENGTH) {
				double average = placementSpeedHistory.stream().mapToDouble(value -> value).average().orElse(500);
				boolean inOneLine = placementHistory.isStraight(0);
				boolean noSneaking = placedAt - movementData.lastTimeSneaking > 6000;
				double limit = 500;

				int speedLevel = potions.speed().level();
				limit /= 0.15 * speedLevel * speedLevel + 1;

				if (average < limit && inOneLine && noSneaking) {
					int ticksPerBlock = (int) (average / 50d);
					Violation violation = Violation.builderFor(Scaffold.class)
						.forPlayer(user.player()).withDefaultThreshold()
						.withTranslatedMessage(COMMON_FLAG_MESSAGE_KEY)
						.withDetails(ticksPerBlock + " t/b in a straight line without sneaking")
						.appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
						.withVL(3).build();
					ViolationContext violationContext = Modules.violationProcessor().processViolation(violation);
					if (violationContext.violationLevelAfter() > 20) {
						//dmc79
						parentCheck().applyPlacementAnalysisDamageCancel(user, "79");
					}
				}
			}
		} else {
			this.placementHistory.clear();
			this.placementSpeedHistory.clear();
		}
		if (!cancelled) {
			placementHistory.add(block);
		}
	}
}

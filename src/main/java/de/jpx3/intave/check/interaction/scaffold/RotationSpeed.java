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

import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.check.PlayerCheckPart;
import de.jpx3.intave.check.interaction.Scaffold;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.module.violation.ViolationContext;
import de.jpx3.intave.packet.contract.immutable.PlayerMovement;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockPlaceEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static de.jpx3.intave.check.interaction.Scaffold.COMMON_FLAG_MESSAGE_KEY;
import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES;
import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.packet.ListenerStage.AFTER;

public final class RotationSpeed extends PlayerCheckPart<Scaffold> {
	private static final Correction PREVENT_PLACEMENT = Correction.builderFor(Scaffold.class)
		.withType(CorrectionType.BLOCK_PLACEMENT_PREVENTION)
		.withReason("rotation_speed")
		.build();
	private static final int QUEUE_SIZE = 12;
	private static final int MIN_ACTIVATION_DATA = 4;
	// Rotation activity represents one recent bridging sequence. Bounding it by
	// both time and count prevents old sequences from contaminating a new one.
	private static final int MAX_ROTATION_SAMPLES = 5 * 20;
	private static final long ROTATION_WINDOW_MS = 5000;
	// Report suspicious activity first; only deny placements after the shared
	// violation processor confirms that the player crossed a sustained threshold.
	private static final double PREVENTION_VL = 20;
	private final int rotationLimit;
	private final List<RotationSample> rotationHistory = Collections.synchronizedList(new ArrayList<>());
	private final List<PlacedBlock> placementHistory = new CopyOnWriteArrayList<>();
	private volatile long lastBlockPlacement;
	private long denyPlacementRequest;

	public RotationSpeed(User user, Scaffold parentCheck) {
		super(user, parentCheck);
		rotationLimit = (int) parentCheck.configuration().settings().doubleBy("rotation-limit", 3000);
	}

	@OnReceive(stage = AFTER, priority = EARLY)
	public void on(User user, PlayerMovement packet) {
		if (user.meta().movement().ignoresMovement(packet) || packet.isVehicleMove() || !packet.hasRotation()) {
			return;
		}
		MovementMetadata movementData = user.meta().movement();
		float rotationMovement = Math.min(MathHelper.distanceInDegrees(movementData.rotationYaw, movementData.lastRotationYaw), 360);
		long now = System.currentTimeMillis();
		if (now - lastBlockPlacement > 1000 || movementData.ticksPast(TELEPORT) <= 5) {
			// Expire samples while collection is inactive so the next bridge cannot
			// inherit rotation activity from an older sequence.
			discardExpiredRotations(rotationHistory, now);
			return;
		}
		recordRotation(rotationHistory, rotationMovement, now);
	}

	@BukkitEventSubscription
	public void on(BlockPlaceEvent place) {
		Player player = place.getPlayer();
		User user = userOf(player);
		long now = System.currentTimeMillis();
		lastBlockPlacement = now;

		Block blockAgainst = place.getBlockAgainst();
		if (blockAgainst == null) {
			return;
		}

		if (place.isCancelled()) {
			return;
		}
		if (now - denyPlacementRequest < 3000) {
			Modules.correctionProcessor().apply(user, PREVENT_PLACEMENT, () -> place.setCancelled(true));
			return;
		}

		boolean placedBelow = place.getBlock().getY() < player.getLocation().getBlockY();
		if (placedBelow && isBridgeCreation(placementHistory)) {
			// Sum only the current window. A count-only history could combine
			// multiple legitimate bridging sequences into one violation.
			double rotationSum = rotationSum(rotationHistory, now);

			float limit = rotationLimit;
			if (!user.trustFactor().atLeast(TrustFactor.ORANGE)) {
				limit -= 500;
			}
			limit -= 750;

			if (rotationSum > limit) {
				Violation violation = Violation.builderFor(Scaffold.class)
					.forPlayer(player).withDefaultThreshold()
					.withTranslatedMessage(COMMON_FLAG_MESSAGE_KEY)
					.withDetails("high rotation activity while placing blocks")
					.appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
					.withVL(10).build();
				ViolationContext violationContext = Modules.violationProcessor().processViolation(violation);
				// Consume this evidence after reporting it. Reusing the same rotation
				// burst on following placements would repeatedly add violation level.
				rotationHistory.clear();
				// One unusual sequence may alert, but cannot immediately cancel building.
				// Prevention starts only after the shared VL has accumulated.
				if (violationContext.violationLevelAfter() > PREVENTION_VL
					&& Modules.correctionProcessor().apply(user, PREVENT_PLACEMENT, () -> place.setCancelled(true))) {
					denyPlacementRequest = now;
					user.meta().violationLevel().lastBlockPlaceDenyRequest = now;
				}
			}
		}
		if (place.isCancelled()) {
			return;
		}
		if (placementHistory.size() >= QUEUE_SIZE) {
			placementHistory.remove(0);
		}
		BlockPosition blockPosition = new BlockPosition(place.getBlock().getLocation());
		BlockPosition blockAgainstPosition = new BlockPosition(blockAgainst.getLocation());
		placementHistory.add(new PlacedBlock(blockPosition, blockAgainstPosition));
	}

	static void recordRotation(List<RotationSample> history, float movement, long now) {
		// Time expiry defines the activity window; the count cap is a defensive
		// memory bound for clients sending unusually many look packets.
		// A placement can consume the history while a movement packet arrives.
		synchronized (history) {
			discardExpiredRotations(history, now);
			if (history.size() >= MAX_ROTATION_SAMPLES) {
				history.remove(0);
			}
			history.add(new RotationSample(movement, now));
		}
	}

	static double rotationSum(List<RotationSample> history, long now) {
		// Prune at read time because a placement may occur without another look
		// packet that would otherwise trigger recordRotation().
		synchronized (history) {
			discardExpiredRotations(history, now);
			double sum = 0.0;
			for (RotationSample sample : history) {
				sum += sample.movement;
			}
			return sum;
		}
	}

	private static void discardExpiredRotations(List<RotationSample> history, long now) {
		long cutoff = now - ROTATION_WINDOW_MS;
		history.removeIf(sample -> sample.timestamp < cutoff);
	}

	static boolean isBridgeCreation(List<PlacedBlock> blocks) {
		// Count pairs and samples from the same copy-on-write iterator snapshot.
		int placedAgainstHorizontallyCount = 0;
		int connections = 0;
		PlacedBlock previous = null;
		for (PlacedBlock current : blocks) {
			if (previous != null) {
				connections++;
				if (current.placedAgainstPosition.equals(previous.position)
					&& current.position.getBlockY() == previous.position.getBlockY()) {
					placedAgainstHorizontallyCount++;
				}
			}
			previous = current;
		}
		return connections >= MIN_ACTIVATION_DATA - 1 && (double) placedAgainstHorizontallyCount / connections > 0.3;
	}

	public static class PlacedBlock {
		private final BlockPosition position;
		private final BlockPosition placedAgainstPosition;

		public PlacedBlock(BlockPosition position, BlockPosition placedAgainstPosition) {
			this.placedAgainstPosition = placedAgainstPosition;
			this.position = position;
		}
	}

	static final class RotationSample {
		private final float movement;
		private final long timestamp;

		RotationSample(float movement, long timestamp) {
			this.movement = movement;
			this.timestamp = timestamp;
		}
	}

}

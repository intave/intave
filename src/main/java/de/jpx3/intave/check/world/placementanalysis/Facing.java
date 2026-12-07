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

import de.jpx3.intave.check.CheckPart;
import de.jpx3.intave.check.world.PlacementAnalysis;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.BlockInteractionPacket;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MetadataBundle;
import de.jpx3.intave.user.meta.ViolationMetadata;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockPlaceEvent;

import static de.jpx3.intave.check.world.PlacementAnalysis.COMMON_FLAG_MESSAGE;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_14;

public final class Facing extends CheckPart<PlacementAnalysis> {
	public Facing(PlacementAnalysis parentCheck) {
		super(parentCheck);
	}

	@OnReceive(stage = BEFORE)
	public void checkPlacementVector(User user, BlockInteractionPacket packet) {
		if (!packet.hasDirection()) {
			return;
		}
		RawVector3d facing = packet.hitPosition();
		if (facing == null) {
			return;
		}
		boolean usesBlockHitResult = user.protocolVersion() >= VER_1_14;
		if (!validCursorCoordinate(facing.x(), usesBlockHitResult)
			|| !validCursorCoordinate(facing.y(), usesBlockHitResult)
			|| !validCursorCoordinate(facing.z(), usesBlockHitResult)) {
			Violation violation = Violation.builderFor(PlacementAnalysis.class)
				.forUser(user).withMessage(COMMON_FLAG_MESSAGE)
				.withDefaultThreshold()
				.withVL(5).build();
			Modules.violationProcessor().processViolation(violation);
			//dmc14
//      user.nerf(AttackNerfStrategy.CANCEL_FIRST_HIT, "14");
//      user.nerf(AttackNerfStrategy.DMG_LIGHT, "14");
		}
	}

	private static boolean validCursorCoordinate(double value, boolean usesBlockHitResult) {
		if (usesBlockHitResult) {
			// Vanilla measures from the block center so protruding outlines can be hit.
			return Math.abs(value - 0.5D) < 1.0000001D;
		}
		return value >= 0.0D && value <= 1.0D;
	}

	@BukkitEventSubscription(
		ignoreCancelled = true
	)
	public void onPlace(BlockPlaceEvent place) {
		Player player = place.getPlayer();
		User user = userOf(player);
		MetadataBundle meta = user.meta();
		ViolationMetadata violationMetadata = meta.violationLevel();
		if (place.isCancelled()) {
			violationMetadata.facingFailedCounter = -10;
		}
		int facingFailedCounter = violationMetadata.facingFailedCounter;
		if (facingFailedCounter > 3) {
			Violation violation = Violation.builderFor(PlacementAnalysis.class)
				.forPlayer(player)
				.withMessage(COMMON_FLAG_MESSAGE)
				.appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
				.withDetails("repeated placement faults")
				.withVL(0)
				.build();
//      ViolationContext context = Modules.violationProcessor().processViolation(violation);
//      if (context.shouldCounterThreat()) {
//        place.setCancelled(true);
//      }
		}
	}
}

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

import static de.jpx3.intave.adapter.MinecraftVersions.VER1_14_0;
import static de.jpx3.intave.check.world.PlacementAnalysis.COMMON_FLAG_MESSAGE;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;

public final class Facing extends CheckPart<PlacementAnalysis> {
	public Facing(PlacementAnalysis parentCheck) {
		super(parentCheck);
	}

	@OnReceive(stage = BEFORE)
	public void checkPlacementVector(User user, BlockInteractionPacket packet) {
		// The original check read top-level cursor fields, which existed on servers before 1.14.
		if (VER1_14_0.atOrAbove()) {
			return;
		}
		if (!packet.hasDirection()) {
			return;
		}
		RawVector3d facing = packet.hitPosition();
		if (facing == null) {
			return;
		}
		double f1 = facing.x();
		double f2 = facing.y();
		double f3 = facing.z();
		if (f1 < 0 || f2 < 0 || f3 < 0 || f1 > 1 || f2 > 1 || f3 > 1) {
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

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
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.PlayerMovement;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockPlaceEvent;

import java.util.ArrayList;
import java.util.List;

import static de.jpx3.intave.check.interaction.Scaffold.COMMON_FLAG_MESSAGE_KEY;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES;
import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.packet.ListenerStage.AFTER;

public final class SharpRotation extends PlayerCheckPart<Scaffold> {
	private long sharpRotations = 0;
	private long sharpRotationReset = System.currentTimeMillis();
	private long lastBlockPlacement = 0;
	private final List<BlockPosition> lastBlocksPlaced = new ArrayList<>();

	public SharpRotation(User user, Scaffold parentCheck) {
		super(user, parentCheck);
	}

	@OnReceive(stage = AFTER, priority = EARLY)
	public void on(User user, PlayerMovement packet) {
		if (user.meta().movement().ignoresMovement(packet) || packet.isVehicleMove() || !packet.hasRotation()) {
			return;
		}
		MovementMetadata movementData = user.meta().movement();
		float rotationMovement = Math.min(MathHelper.distanceInDegrees(movementData.rotationYaw, movementData.lastRotationYaw), 360);

		boolean recentBlockPlacement = System.currentTimeMillis() - lastBlockPlacement < 2000;
		boolean hit = Math.abs(rotationMovement - 180) < 10;
		if (hit && recentBlockPlacement) {
			sharpRotations++;
		}
	}

	@BukkitEventSubscription
	public void on(BlockPlaceEvent place) {
		Player player = place.getPlayer();

		if (place.getBlockPlaced().getY() < player.getLocation().getBlockY() &&
			place.getBlockPlaced().getY() == place.getBlockAgainst().getY()) {
			if (System.currentTimeMillis() - sharpRotationReset > 10000) {
				sharpRotations -= 1;
				sharpRotations /= 2;
				sharpRotationReset = System.currentTimeMillis();
			}
			lastBlockPlacement = System.currentTimeMillis();
			if (sharpRotations > 4 && lastBlocksPlaced.contains(new BlockPosition(place.getBlockAgainst().getLocation()))) {
				String details = "maintains sharp 180deg rotations";
				Violation violation = Violation.builderFor(Scaffold.class)
					.forPlayer(player).withTranslatedMessage(COMMON_FLAG_MESSAGE_KEY).withDetails(details)
					.appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
					.withDefaultThreshold()
					.withVL(sharpRotations > 10 ? 10 : 0).build();
				Modules.violationProcessor().processViolation(violation);
				Correction correction = Correction.builderFor(Scaffold.class)
					.withType(CorrectionType.BLOCK_PLACEMENT_PREVENTION)
					.withReason("sharp_rotation")
					.withDetails(details)
					.build();
				if (!place.isCancelled()) {
					Modules.correctionProcessor().apply(owningUser(), correction, () -> place.setCancelled(true));
				}
			}
		}
		if (place.isCancelled()) {
			return;
		}
		if (lastBlocksPlaced.size() > 10) {
			lastBlocksPlaced.remove(0);
		}
		lastBlocksPlaced.add(new BlockPosition(place.getBlockPlaced().getLocation()));
	}
}

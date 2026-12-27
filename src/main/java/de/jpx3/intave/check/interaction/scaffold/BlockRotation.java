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

import de.jpx3.intave.block.access.BlockInteractionAccess;
import de.jpx3.intave.block.access.VolatileBlockAccess;
import de.jpx3.intave.check.PlayerCheckPart;
import de.jpx3.intave.check.interaction.Scaffold;
import de.jpx3.intave.gc.GarbageCollector;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.ItemUseRequest;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.AbilityMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.List;

import static de.jpx3.intave.check.interaction.Scaffold.COMMON_FLAG_MESSAGE_KEY;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES;
import static de.jpx3.intave.packet.ListenerPriority.EARLY;

public final class BlockRotation extends PlayerCheckPart<Scaffold> {
	private final List<Long> placementSpeedHistory = GarbageCollector.watch(new ArrayList<>());
	private long lastPlacement;
	private double vl;

	public BlockRotation(User user, Scaffold parentCheck) {
		super(user, parentCheck);
	}

	@OnReceive(priority = EARLY)
	public void receivePlacementPacket(User user, ItemUseRequest packet) {
		MovementMetadata movement = user.meta().movement();
		AbilityMetadata abilities = user.meta().abilities();

		BlockPosition blockPosition = packet.blockPosition();

		if (blockPosition == null || movement.isInVehicle() || packet.isDirectItemUseRequest() || !user.canInspectBlockTarget(blockPosition)) {
			return;
		}

		Direction direction = packet.direction();
		if (direction == null) {
			return;
		}

		Material clickedType = VolatileBlockAccess.typeAccess(user, blockPosition);
		boolean clickableInteraction = BlockInteractionAccess.isClickable(clickedType);
		Material heldItemType = user.meta().inventory().heldItemType();
		boolean interactionIsPlacement = heldItemType != Material.AIR && heldItemType.isBlock() && !clickableInteraction && !abilities.inGameMode(GameMode.ADVENTURE);

		if (!interactionIsPlacement || direction.axis().isVertical()) {
			return;
		}

		placementSpeedHistory.add(Math.min(1000, System.currentTimeMillis() - lastPlacement));
		lastPlacement = System.currentTimeMillis();
		double average = 500;

		if (placementSpeedHistory.size() >= 8) {
			average = placementSpeedHistory.stream().mapToDouble(value -> value).average().orElse(500);
			placementSpeedHistory.remove(0);
		}

		if (movement.rotationPitch > 85 && average < 400) {
			if (vl++ > 3) {
				int pitch = (int) movement.rotationPitch;
				int ticksPerBlock = (int) (average / 50d);
				String details = "pitch of " + pitch + " placing blocks in " + ticksPerBlock + " t/b";
				Violation violation = Violation.builderFor(Scaffold.class)
					.forUser(user).withTranslatedMessage(COMMON_FLAG_MESSAGE_KEY).withDetails(details)
					.appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
					.withDefaultThreshold()
					.withVL(10).build();
				Modules.violationProcessor().processViolation(violation);
			}
		} else if (vl > 0) {
			vl *= 0.98;
			vl -= 0.002;
		}
	}
}

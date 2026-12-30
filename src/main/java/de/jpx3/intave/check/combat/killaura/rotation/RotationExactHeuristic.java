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

package de.jpx3.intave.check.combat.killaura.rotation;

import de.jpx3.intave.check.combat.Killaura;
import de.jpx3.intave.check.combat.killaura.ClassicHeuristic;
import de.jpx3.intave.check.combat.killaura.HeuristicsClassicType;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.mitigate.AttackNerfStrategy;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.contract.immutable.PlayerRotation;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.AttackMetadata;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.user.meta.MetadataBundle;
import de.jpx3.intave.user.meta.MovementMetadata;

import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.packet.ListenerStage.AFTER;

public class RotationExactHeuristic extends ClassicHeuristic<RotationExactHeuristic.RotationExactHeuristicMeta> {
  public RotationExactHeuristic(Killaura parentCheck) {
    super(parentCheck, HeuristicsClassicType.ROTATION_EXACT, RotationExactHeuristicMeta.class);
  }

  @OnReceive(stage = AFTER, priority = EARLY)
  public void receiveMovement(User user, PlayerRotation packet) {
    if (user.meta().movement().ignoresMovement(packet) || user.meta().movement().isRiderLook(packet)) return;
    MetadataBundle meta = user.meta();
    MovementMetadata movementData = meta.movement();
    AttackMetadata attackData = meta.attack();
    Entity attackedEntity = attackData.lastAttackedEntity();

    if (movementData.ticksPast(TELEPORT) < 20) {
      return;
    }

    if (attackedEntity == null || !attackedEntity.moving(0.05) || !attackData.recentlyAttacked(1000)) {
      return;
    }

    float rotationYaw = movementData.rotationYaw;
    float yawSpeed = MathHelper.distanceInDegrees(rotationYaw, movementData.lastRotationYaw);
    if (yawSpeed > 1.0) {
      float perfectYaw = attackData.perfectYaw();
      float closestPerfectYaw = attackData.perfectClosestYaw();
      // The client accumulates yaw. Subtracting in float can round a near miss to a whole turn.
      double yaw = rotationYaw % 360.0;
      // Clamping to the bounding box often gives an exact cardinal angle.
      boolean exactCenterYaw = perfectYaw % 90 != 0 && (yaw - perfectYaw) % 360 == 0;
      boolean exactClosestYaw = closestPerfectYaw % 90 != 0 && (yaw - closestPerfectYaw) % 360 == 0;
      if (exactCenterYaw || exactClosestYaw) {
        flag(user, "violation.exactYaw", "");
        user.nerf(AttackNerfStrategy.CRITICALS, Killaura.class, nerfId);
      }
    }

    float pitchSpeed = Math.abs(movementData.rotationPitch - movementData.lastRotationPitch);
    float perfectPitch = attackData.perfectPitch();
    float distanceToPerfectPitch = Math.abs(movementData.rotationPitch - perfectPitch);
    if (pitchSpeed > 1.0 && distanceToPerfectPitch == 0 && perfectPitch != 0) {
      flag(user, "violation.exactPitch", "");
      user.nerf(AttackNerfStrategy.CRITICALS, Killaura.class, nerfId);
    }
  }

  public static class RotationExactHeuristicMeta extends CheckCustomMetadata {
  }
}

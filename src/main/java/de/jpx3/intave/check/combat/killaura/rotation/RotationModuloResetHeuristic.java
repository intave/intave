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

import de.jpx3.intave.version.ProtocolVersions;
import de.jpx3.intave.check.combat.Killaura;
import de.jpx3.intave.check.combat.killaura.ClassicHeuristic;
import de.jpx3.intave.check.combat.killaura.HeuristicsClassicType;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.contract.immutable.PlayerRotation;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.*;
import de.jpx3.intave.world.raytrace.Raytrace;
import de.jpx3.intave.world.raytrace.Raytracing;

import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.packet.ListenerStage.AFTER;

public final class RotationModuloResetHeuristic extends ClassicHeuristic<RotationModuloResetHeuristic.RotationModuloResetHeuristicMeta> {

	public RotationModuloResetHeuristic(Killaura parentCheck) {
    super(parentCheck, HeuristicsClassicType.ROTATION_MODULO_RESET, RotationModuloResetHeuristicMeta.class);
	}

  @OnReceive(stage = AFTER, priority = EARLY)
  public void receiveMovementPacket(User user, PlayerRotation packet) {
    if (user.meta().movement().ignoresMovement(packet) || user.meta().movement().isRiderLook(packet)) return;
    MovementMetadata movementData = user.meta().movement();
    AttackMetadata attackData = user.meta().attack();
    RotationModuloResetHeuristicMeta heuristicMeta = metaOf(user);

    Entity attackedEntity = attackData.lastAttackedEntity();
    if (attackedEntity == null || attackData.recentlySwitchedEntity(5000) || movementData.ticksPast(TELEPORT) < 100) {
      return;
    }

    float rotationYaw = movementData.rotationYaw;
    float lastRotationYaw = movementData.lastRotationYaw;

    /*
    1: Check stage
     */
    if (heuristicMeta.roundedRotationLooking) {
      if (entityInLineOfSight(user)) {
        float penaltyYaw = movementData.lastRotationYaw;
        if (penaltyYaw != 0) {
          flag(user, "violation.reset", "");
        }
      }
      heuristicMeta.roundedRotationLooking = false;
      return;
    }

    /*
    2: Prepare for stage 1
     */
    if (attackData.recentlyAttacked(1000) && attackData.lastReach() > 1.0) {
      if (isSuspiciousYawJump(rotationYaw, lastRotationYaw) && entityInLineOfSight(user)) {
        heuristicMeta.roundedRotationLooking = true;
      }
    }
  }

  static boolean isSuspiciousYawJump(float rotationYaw, float lastRotationYaw) {
    float receivedDistance = Math.abs(rotationYaw - lastRotationYaw);
    boolean roundingConditions = Math.abs(rotationYaw) <= 360 && Math.abs(lastRotationYaw) <= 360;
    return roundingConditions && receivedDistance > 100;
  }

  private boolean entityInLineOfSight(User user) {
    MetadataBundle meta = user.meta();
    AttackMetadata attackData = meta.attack();
    MovementMetadata movementData = meta.movement();
    ProtocolMetadata clientData = meta.protocol();
    boolean alternativePositionY = clientData.protocolVersion() <= ProtocolVersions.VER_1_8;
    Raytrace raytraceTraceResult = Raytracing.blockIgnoringEntityRaytrace(
      user.player(),
      attackData.lastAttackedEntity(),
      alternativePositionY,
      movementData.lastPositionX,
      movementData.lastPositionY,
      movementData.lastPositionZ,
      movementData.rotationYaw,
      movementData.rotationPitch,
      0.1f
    );
    return !raytraceTraceResult.missed();
  }

  public static final class RotationModuloResetHeuristicMeta extends CheckCustomMetadata {
    private boolean roundedRotationLooking;
  }
}

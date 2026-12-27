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

package de.jpx3.intave.check.movement.evaluation;

import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.block.type.BlockTypeAccess;
import de.jpx3.intave.check.movement.environment.MoveMetric;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.math.Hypot;
import de.jpx3.intave.player.effect.Effect;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.meta.MovementMetadata;

import static de.jpx3.intave.check.movement.environment.MoveMetric.*;

public final class LegacyWebContact {
  private static final double HORIZONTAL_FACTOR = 0.25;
  private static final double VERTICAL_FACTOR = 0.05F;
  private static final MoveMetric[] EXTERNAL_CHANGES = {
    TELEPORT, VEHICLE_DETACHMENT, EXTERNAL_VELOCITY, VELOCITY, RECEIVED_VELOCITY_PACKET,
    BLOCK_PLACEMENT, WATERFLOW_PUSH, RIPTIDE_SPIN
  };
  private static final MoveMetric[] CONTACT_CHANGES = {
    IN_WATER, IN_LAVA, NEARBY_COLLISION_INACCURACY, STEP, SLIME_BLOCK, ELYTRA_FLYING
  };

  private final Position origin;
  private final double nextMotionY;
  private final boolean grounded;
  private final boolean settled;
  private final boolean reportsEveryTick;
  private int omittedPositions;

  public LegacyWebContact(MovementMetadata movement) {
    origin = movement.lastReportedPosition();
    nextMotionY = movement.baseMotionY();
    grounded = movement.onGround();
    settled = movement.reportedWebContact != null;
    reportsEveryTick = movement.user().meta().protocol().emptyFlyingPacketsAreExplicitlySent();
  }

  public void omitPosition() {
    omittedPositions++;
  }

  public Deviation evaluate(MovementMetadata movement, Motion prediction) {
    int ticks = omittedPositions + 1;
    if (!stableContact(movement, ticks)) {
      return Deviation.NONE;
    }

    // From 1.9 the client can skip entire packets, even between consecutive position reports.
    double uncertainty = reportsEveryTick && omittedPositions == 0
      ? 0 : movement.user().meta().protocol().flyingPacketUncertaintyRadius();
    BoundingBox bounds = BoundingBox.fromPosition(movement.user(), movement, origin);
    if (!Collision.rasterizedTypeSearch(movement.user(), bounds.shrink(0.001 + uncertainty), BlockTypeAccess.WEB)) {
      return Deviation.NONE;
    }

    double horizontal = horizontalExcess(movement, bounds, uncertainty, prediction.horizontalLength());
    double vertical = verticalDeviation(movement, bounds, uncertainty, -prediction.motionY());
    return horizontal > 0 || vertical > 0 ? new Deviation(ticks, horizontal, vertical) : Deviation.NONE;
  }

  private double horizontalExcess(MovementMetadata movement, BoundingBox bounds, double uncertainty, double predicted) {
    double distance = Hypot.fast(movement.positionX() - origin.getX(), movement.positionZ() - origin.getZ());
    if (!settled || movement.collidedHorizontally() || distance <= predicted) {
      return 0;
    }

    double acceleration = movement.jumpMovementFactor(true);
    if (airborne(movement) && Collision.nonePresent(movement.user(), movement, bounds.grow(uncertainty + 0.001))) {
      acceleration = Math.max(acceleration, movement.rawJumpMovementFactor() + 0.006F);
      if (reportsEveryTick) {
        uncertainty = Math.min(uncertainty, omittedPositions * acceleration * HORIZONTAL_FACTOR);
      }
    } else {
      acceleration = Math.max(acceleration, Math.max(movement.friction(true), movement.aiMoveSpeed(true)));
      if (movement.isSprinting() || movement.lastSprinting() || movement.hasSprintSpeed()) {
        acceleration += 0.2F;
      }
    }
    double allowed = Math.max(predicted, acceleration * HORIZONTAL_FACTOR);
    return Math.max(0, distance - allowed - uncertainty - 0.0007);
  }

  private double verticalDeviation(MovementMetadata movement, BoundingBox bounds, double uncertainty, double predictedFall) {
    double fall = Math.max(0, origin.getY() - movement.positionY());
    double gravityStep = movement.gravity() * 0.98F;
    double allowed = Math.max(predictedFall, gravityStep * VERTICAL_FACTOR);
    double excess = settled ? Math.max(0, fall - allowed - uncertainty - 0.00001) : 0;
    if (omittedPositions == 0 || nextMotionY >= 0 || !airborne(movement)) {
      return excess;
    }

    // Each observed tick clears velocity in the web before gravity acts again.
    double expectedFall = (Math.min(-nextMotionY, gravityStep) + omittedPositions * gravityStep) * VERTICAL_FACTOR;
    double missing = expectedFall - fall;
    if (missing <= uncertainty || movement.user().meta().abilities().potions().has(Effect.LEVITATION)) {
      return excess;
    }
    BoundingBox path = bounds.grow(uncertainty).expand(0, -expectedFall, 0);
    return Collision.nonePresent(movement.user(), movement, path) ? Math.max(excess, missing) : excess;
  }

  private boolean airborne(MovementMetadata movement) {
    return !grounded && !movement.lastOnGround() && !movement.onGround();
  }

  private boolean stableContact(MovementMetadata movement, int ticks) {
    return omittedPositions <= 20 && movement.ticks(IN_WEB) >= ticks
      && movement.simulator() == Simulators.PLAYER && !movement.flying() && !movement.isInVehicle() && !movement.isSleeping()
      && !movement.inRespawnScreen && !movement.inRecovery && !movement.inWater() && !movement.inLava()
      && !movement.pushedByEntity() && !movement.physicsUnpredictableVelocityExpected()
      && movement.pistonMotionToleranceRemaining() == 0 && movement.shulkerXToleranceRemaining() == 0
      && movement.shulkerYToleranceRemaining() == 0 && movement.shulkerZToleranceRemaining() == 0
      && !occurredWithin(movement, ticks, CONTACT_CHANGES)
      && !occurredWithin(movement, ticks + 1, EXTERNAL_CHANGES);
  }

  private boolean occurredWithin(MovementMetadata movement, int ticks, MoveMetric[] metrics) {
    for (MoveMetric metric : metrics) {
      if (movement.ticksPast(metric) <= ticks) {
        return true;
      }
    }
    return false;
  }

  public static final class Deviation {
    public static final Deviation NONE = new Deviation(0, 0, 0);
    public final int ticks;
    public final double horizontal;
    public final double vertical;

    private Deviation(int ticks, double horizontal, double vertical) {
      this.ticks = ticks;
      this.horizontal = horizontal;
      this.vertical = vertical;
    }
  }
}

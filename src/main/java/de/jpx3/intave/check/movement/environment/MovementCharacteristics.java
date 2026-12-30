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

package de.jpx3.intave.check.movement.environment;

import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.LivingAttributes;

import static de.jpx3.intave.block.collision.Collision.rasterizedLiquidPresentSearch;
import static de.jpx3.intave.share.ClientMath.clamp_float;
import static de.jpx3.intave.share.ClientMath.floor;

public final class MovementCharacteristics {
  public static double jumpMotionFor(LivingAttributes body, float jumpUpwardsMotion) {
    return jumpUpwardsMotion + (float) (body.potions().jumpBoost().level() * 0.1);
  }

  public static float resolveFriction(
    User user, SimulationEnvironment environment,
    boolean sprinting,
    double positionX, double positionY, double positionZ
  ) {
    return environment.lastOnGround()
      ? groundAcceleration(user, environment, environment.aiMoveSpeed(sprinting), positionX, positionY, positionZ)
      : environment.jumpMovementFactor(sprinting);
  }

  public static float groundAcceleration(
    User user, SimulationEnvironment environment, float moveSpeed,
    double positionX, double positionY, double positionZ
  ) {
    float blockFriction = currentBlockFriction(
      user, environment,
      positionX,
      positionY - environment.frictionPosSubtraction(),
      positionZ
    );
    if (user.meta().protocol().supportsMovementAttributes()) {
      blockFriction = computeModifiedFriction(blockFriction, (float) environment.body().frictionModifier());
      return blockFriction > 0.6F
        ? moveSpeed * (0.21600002F / (blockFriction * blockFriction * blockFriction))
        : moveSpeed;
    }
    float slipperiness = blockFriction * 0.91F;
    float legacyGroundAcceleration = environment.frictionMultiplier()
      / (slipperiness * slipperiness * slipperiness);
    return moveSpeed * legacyGroundAcceleration;
  }

  public static float currentBlockFriction(
    User user,
    SimulationEnvironment environment,
    double blockPositionX,
    double blockPositionY,
    double blockPositionZ
  ) {
    Material type;

    boolean improvedSlipperiness = user.meta().protocol().trailsAndTailsUpdate();
    if (improvedSlipperiness) {
      type = environment.frictionMaterial();
    } else {
      type = user.blocks().typeAt(blockPositionX, blockPositionY, blockPositionZ);
    }

    return type.properties(user.protocolVersion()).friction();
  }

  public static float computeModifiedFriction(float friction, float modifier) {
    return clamp_float(1.0F - (1.0F - friction) * modifier, 0.0F, 1.0F);
  }

  public static boolean isOffsetPositionInLiquid(
    User user, SimulationEnvironment environment,
    BoundingBox entityBoundingBox,
    double x, double y, double z
  ) {
    BoundingBox boundingBox = entityBoundingBox.offset(x, y, z);
    return Collision.nonePresent(user, environment, boundingBox) && !rasterizedLiquidPresentSearch(user, boundingBox);
  }

  public static boolean onClimbable(User user, double positionX, double positionY, double positionZ) {
    BlockPosition position = new BlockPosition(floor(positionX), floor(positionY), floor(positionZ));
    BlockState state = user.blocks().stateAt(position);
    return state.block().climbable(user, state, user.blocks(), position);
  }
}

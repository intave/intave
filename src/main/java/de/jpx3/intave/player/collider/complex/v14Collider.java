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

package de.jpx3.intave.player.collider.complex;

import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.user.User;

import static de.jpx3.intave.share.Direction.Axis.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_18;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_20_5;

public final class v14Collider implements Collider {
  @Override
  public SimulationResult collide(
    User user,
    SimulationEnvironment environment,
    Motion offsetMotion,
    double positionX,
    double positionY,
    double positionZ,
    boolean inWeb
  ) {
    // webs
    if (inWeb && (user.protocolVersion() < VER_1_20_5 || environment.motionMultiplier() == null)) {
      offsetMotion.motionX *= 0.25D;
      offsetMotion.motionY *= 0.05f;
      offsetMotion.motionZ *= 0.25D;
    }

    Motion actualMotion = inWeb ? Motion.newEmpty() : offsetMotion.copy();

    boolean edgeSneak = backOffFromEdge(user, environment, offsetMotion);

    // "collide"
    double afterBOFEMotionX = offsetMotion.motionX;
    double afterBOFEMotionY = offsetMotion.motionY;
    double afterBOFEMotionZ = offsetMotion.motionZ;

    boolean[] stepped = new boolean[1];
    boolean boat = environment.simulator() == Simulators.BOAT;
    offsetMotion.setTo(motionAfterCollision(user, environment, offsetMotion, stepped, boat));

    boolean collidedVertically = afterBOFEMotionY != offsetMotion.motionY;
    boolean collidedX = !epsilonEquals(afterBOFEMotionX, offsetMotion.motionX);
    boolean collidedZ = !epsilonEquals(afterBOFEMotionZ, offsetMotion.motionZ);
    boolean collidedHorizontally = collidedX || collidedZ;
    boolean onGround = afterBOFEMotionY != offsetMotion.motionY && afterBOFEMotionY < 0.0;
    // From 1.18 Entity.move reuses the horizontal contact flags when clearing velocity.
    boolean resetOnContact = boat && user.protocolVersion() >= VER_1_18;
    boolean moveResetX = resetOnContact ? collidedX : afterBOFEMotionX != offsetMotion.motionX;
    boolean moveResetZ = resetOnContact ? collidedZ : afterBOFEMotionZ != offsetMotion.motionZ;
//    if (moveResetX) {
//      actualMotion.motionX = 0.0D;
//    }
//    if (moveResetZ) {
//      actualMotion.motionZ = 0.0D;
//    }
    return new SimulationResult(
      actualMotion.copy(),
      offsetMotion.copy(),
      null,
      onGround,
      collidedHorizontally,
      collidedVertically,
      moveResetX,
      moveResetZ,
      stepped[0],
      edgeSneak,
      environment.stepHeight()
    );
  }

  private Motion motionAfterCollision(User user, SimulationEnvironment environment, Motion motion, boolean[] stepped, boolean boat) {
    BoundingBox aabb = environment.boundingBox();
    BlockShape collisionShape = Collision.shape(user, environment, aabb.expand(motion));
    if (boat && !collisionShape.isEmpty()) {
      motion.clearSmallComponents(1.0E-7);
    }
    Motion firstCollision = motion.length() == 0.0D ? motion : collideSingleBox(motion, aabb, collisionShape);
    boolean xChange = motion.motionX != firstCollision.motionX;
    boolean yChange = motion.motionY != firstCollision.motionY;
    boolean zChange = motion.motionZ != firstCollision.motionZ;
    boolean onGroundOrFalling = environment.onGround() || yChange && motion.motionY < 0.0D;
    if (environment.stepHeight() > 0.0F && onGroundOrFalling && (xChange || zChange)) {
      // The initial sweep can end below a ceiling that intersects the raised body.
      collisionShape = Collision.shape(user, environment, aabb.expand(motion).expand(0.0D, environment.stepHeight(), 0.0D));
      Motion firstStep = collideSingleBox(new Motion(motion.motionX, environment.stepHeight(), motion.motionZ), aabb, collisionShape);
      Motion secondStep = collideSingleBox(new Motion(0.0D, environment.stepHeight(), 0.0D), aabb.expand(motion.motionX, 0.0D, motion.motionZ), collisionShape);

      if (secondStep.motionY < environment.stepHeight()) {
        Motion thirdStep = collideSingleBox(new Motion(motion.motionX, 0.0D, motion.motionZ), aabb.move(secondStep), collisionShape).add(secondStep);
        if (thirdStep.horizontalLengthSqr() > firstStep.horizontalLengthSqr()) {
          firstStep = thirdStep;
        }
      }
      if (firstStep.horizontalLengthSqr() > firstCollision.horizontalLengthSqr()) {
        stepped[0] = true;
        return firstStep.add(collideSingleBox(new Motion(0.0D, -firstStep.motionY + motion.motionY, 0.0D), aabb.move(firstStep), collisionShape));
      }
    }
    return firstCollision;
  }

  private Motion collideSingleBox(Motion input, BoundingBox playerBox, BlockShape collision) {
    if (collision.isEmpty()) {
      return input;
    }
    double motionX = input.motionX;
    double motionY = input.motionY;
    double motionZ = input.motionZ;
    if (motionY != 0.0D) {
      motionY = collision.allowedOffset(Y_AXIS, playerBox, motionY);
      if (motionY != 0.0D) {
        playerBox = playerBox.offset(0.0D, motionY, 0.0D);
      }
    }
    boolean zAxisDominant = Math.abs(motionX) < Math.abs(motionZ);
    if (zAxisDominant && motionZ != 0.0D) {
      motionZ = collision.allowedOffset(Z_AXIS, playerBox, motionZ);
      if (motionZ != 0.0D) {
        playerBox = playerBox.offset(0.0D, 0.0D, motionZ);
      }
    }
    if (motionX != 0.0D) {
      motionX = collision.allowedOffset(X_AXIS, playerBox, motionX);
      if (!zAxisDominant && motionX != 0.0D) {
        playerBox = playerBox.offset(motionX, 0.0D, 0.0D);
      }
    }
    if (!zAxisDominant && motionZ != 0.0D) {
      motionZ = collision.allowedOffset(Z_AXIS, playerBox, motionZ);
    }
    return new Motion(motionX, motionY, motionZ);
  }

  private static boolean epsilonEquals(double a, double b) {
    return Math.abs(b - a) < (double) 0.00001f;
  }
}

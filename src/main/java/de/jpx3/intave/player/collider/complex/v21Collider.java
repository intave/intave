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
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.user.User;
import it.unimi.dsi.fastutil.doubles.DoubleOpenHashSet;
import it.unimi.dsi.fastutil.doubles.DoubleSet;
import it.unimi.dsi.fastutil.floats.FloatArraySet;
import it.unimi.dsi.fastutil.floats.FloatArrays;
import it.unimi.dsi.fastutil.floats.FloatSet;

import java.util.Arrays;

import static de.jpx3.intave.share.Direction.Axis.*;

public final class v21Collider implements Collider {
  private static final double HORIZONTAL_COLLISION_EPSILON = 1.0E-5F;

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
    if (inWeb && environment.motionMultiplier() == null) {
      offsetMotion.motionX *= 0.25D;
      offsetMotion.motionY *= 0.05f;
      offsetMotion.motionZ *= 0.25D;
    }

    Motion actualMotion = inWeb ? Motion.newEmpty() : offsetMotion.copy();

    boolean edgeSneak = backOffFromEdge(user, environment, offsetMotion);

    Motion maybeBackOffFromEdgeResult = Motion.copyFrom(offsetMotion);

    // "collide"
    double initialX = offsetMotion.motionX;
    double initialY = offsetMotion.motionY;
    double initialZ = offsetMotion.motionZ;

    boolean[] stepped = new boolean[1];
    boolean boat = environment.simulator() == Simulators.BOAT;
    offsetMotion.setTo(motionAfterCollision(user, environment, offsetMotion, stepped, boat));

    boolean collidedVertically = initialY != offsetMotion.motionY;
    // Entity.move uses Mth.equal for horizontal contacts even when Shapes.collide rounded an axis to zero.
    boolean moveResetX = boat ? Math.abs(initialX - offsetMotion.motionX) >= HORIZONTAL_COLLISION_EPSILON : initialX != offsetMotion.motionX;
    boolean moveResetZ = boat ? Math.abs(initialZ - offsetMotion.motionZ) >= HORIZONTAL_COLLISION_EPSILON : initialZ != offsetMotion.motionZ;
    boolean collidedHorizontally = moveResetX || moveResetZ;
    boolean onGround = initialY != offsetMotion.motionY && initialY < 0.0;

    return new SimulationResult(
      Motion.copyFrom(actualMotion),
      Motion.copyFrom(offsetMotion),
      Motion.copyFrom(maybeBackOffFromEdgeResult),
      onGround,
      collidedHorizontally,
      collidedVertically,
      moveResetX,
      moveResetZ,
      stepped[0], edgeSneak,
      environment.stepHeight()
    );
  }

  private Motion motionAfterCollision(User user, SimulationEnvironment environment, Motion motion, boolean[] stepped, boolean boat) {
    BoundingBox box = environment.boundingBox();
    BlockShape collisionShape = Collision.shape(user, environment, box.expand(motion));
    // Shapes.collide checks each component only when there is a shape to process.
    if (boat && !collisionShape.isEmpty()) {
      motion.clearSmallComponents(1.0E-7);
    }
    Motion firstCollision = motion.length() == 0.0D ? motion : collideSingleBox(motion, box, collisionShape);
    boolean xChange = motion.motionX != firstCollision.motionX;
    boolean yChange = motion.motionY != firstCollision.motionY;
    boolean zChange = motion.motionZ != firstCollision.motionZ;
    boolean yChangeAndFalling = yChange && motion.motionY < 0.0D;
    if (environment.stepHeight() > 0.0F && (yChangeAndFalling || environment.onGround()) && (xChange || zChange)) {
      BoundingBox box2 = yChangeAndFalling ? box.offset(0, firstCollision.motionY, 0) : box;
      BoundingBox box3 = box2.expand(motion.motionX, environment.stepHeight(), motion.motionZ);
      if (!yChangeAndFalling) {
        box3 = box3.expand(0, -0.00001f, 0);
      }
      BlockShape newCollisionShape = Collision.shape(user, environment, box3);
      BlockShape combinedShape = BlockShapes.merge(collisionShape, newCollisionShape);
      float[] floats = collectCandidateStepUpHeights(box2, combinedShape, (float) environment.stepHeight(), (float) firstCollision.motionY);
      for (float step : floats) {
        Motion simulatedStep = motion.copy();
        simulatedStep.motionY = step;
        Motion stepCappedMotion = collideSingleBox(simulatedStep, box2, combinedShape);
        if (stepCappedMotion.horizontalLengthSqr() > firstCollision.horizontalLengthSqr()) {
          double boxYShift = box.minY - box2.minY;
          return stepCappedMotion.add(0.0D, -boxYShift, 0.0D);
        }
      }
    }
    return firstCollision;
  }

  private float[] collectCandidateStepUpHeights(
    BoundingBox box, BlockShape blockShape,
    float stepHeight, float step
  ) {
    if (blockShape.isEmpty()) {
      return FloatArrays.EMPTY_ARRAY;
    }
    DoubleSet coords = new DoubleOpenHashSet();
    blockShape.appendUnsortedCoordsTo(Y_AXIS, coords);
    double[] coordsArray = coords.toDoubleArray();
    Arrays.sort(coordsArray);
    FloatSet candidates = new FloatArraySet();
    for (double coord : coordsArray) {
      float requiredStep = (float) (coord - box.minY);
      if (!(requiredStep < 0) && requiredStep != step) {
        if (requiredStep > stepHeight) {
          break;
        }
        candidates.add(requiredStep);
      }
    }
    if (candidates.isEmpty()) {
      return FloatArrays.EMPTY_ARRAY;
    }
    float[] result = candidates.toFloatArray();
    Arrays.sort(result);
    return result;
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
}

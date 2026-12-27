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

package de.jpx3.intave.world.raytrace;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.diagnostic.timings.Timings;
import de.jpx3.intave.math.SinusCache;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.player.ActionBar;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.MovingObjectPosition;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.PositionAndRotation;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.AbilityMetadata;
import de.jpx3.intave.user.meta.MetadataBundle;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.user.meta.ProtocolMetadata;

import static de.jpx3.intave.check.movement.environment.MoveMetric.SNEAKING;

public final class Raytracing {
  private static final UniversalRaytracer RAYTRACER = new UniversalRaytracer();
  private static final boolean[] PESSIMISTIC_BOOLEAN_ORDER = new boolean[]{false, true};

  public static float reachDistanceOf(User user) {
    return reachDistanceOf(user.meta());
  }

  public static float reachDistanceOf(MetadataBundle meta) {
    return reachDistanceOf(meta.abilities(), meta.protocol());
  }

  static float reachDistanceOf(AbilityMetadata abilities, ProtocolMetadata protocol) {
    float fallback = abilities.inGameMode(GameMode.CREATIVE) ? 5.0F : 3.0F;
    if (!protocol.supportsInteractionRangeAttributes()) {
      return fallback;
    }
    return (float) abilities.entityInteractionRange();
  }

  public static double blockReachDistanceOf(User user) {
    return blockReachDistanceOf(user.meta());
  }

  public static double blockReachDistanceOf(MetadataBundle meta) {
    return blockReachDistanceOf(meta.abilities(), meta.protocol());
  }

  static double blockReachDistanceOf(AbilityMetadata abilities, ProtocolMetadata protocol) {
    double fallback = abilities.inGameMode(GameMode.CREATIVE) ? 5.0D : 4.5D;
    if (!protocol.supportsInteractionRangeAttributes()) {
      return fallback;
    }
    return abilities.blockInteractionRange();
  }

  public static @Nullable MovingObjectPosition targetedBlock(User user, Position eyes) {
    RawVector3d look = user.meta().movement().lookVector();
    Position end = eyes.add(look.scale(blockReachDistanceOf(user)));
    return RAYTRACER.raytraceLoaded(user, eyes, end);
  }

  /**
   * Calculates the reach with and without mouse delay fix and returns the smallest calculated reach
   *
   * @return
   */
  public static Raytrace doubleMDFBlockConstraintEntityRaytrace(
    User user, Entity entity, boolean alternativePositionY,
    double lastPositionX, double lastPositionY, double lastPositionZ,
    float lastRotationYaw,
    float rotationYaw, float rotationPitch,
    double expandHitbox, boolean withoutMouseDelayFix
  ) {
    return doubleMDFBlockConstraintEntityRaytrace(
      user, entity, alternativePositionY,
      lastPositionX, lastPositionY, lastPositionZ,
      lastRotationYaw, rotationYaw, rotationPitch,
      expandHitbox, withoutMouseDelayFix, reachDistanceOf(user)
    );
  }

  public static Raytrace doubleMDFBlockConstraintEntityRaytrace(
    User user, Entity entity, boolean alternativePositionY,
    double lastPositionX, double lastPositionY, double lastPositionZ,
    float lastRotationYaw,
    float rotationYaw, float rotationPitch,
    double expandHitbox, boolean withoutMouseDelayFix, double attackReachDistance
  ) {
    return doubleMDFBlockConstraintEntityRaytrace(
      user, entity.reachHitbox(alternativePositionY), lastPositionX, lastPositionY, lastPositionZ,
      lastRotationYaw, rotationYaw, rotationPitch, expandHitbox, withoutMouseDelayFix, attackReachDistance
    );
  }

  public static Raytrace doubleMDFBlockConstraintEntityRaytrace(
    User user, BoundingBox hitbox, double lastPositionX, double lastPositionY, double lastPositionZ,
    float lastRotationYaw, float rotationYaw, float rotationPitch,
    double expandHitbox, boolean withoutMouseDelayFix, double attackReachDistance
  ) {
    return doubleMDFBlockConstraintEntityRaytrace(user, hitbox, lastPositionX, lastPositionY, lastPositionZ,
      lastRotationYaw, rotationYaw, rotationPitch, expandHitbox, withoutMouseDelayFix, attackReachDistance,
      new EyeHeights(user, user.meta().movement().pose()));
  }

  public static Raytrace doubleMDFBlockConstraintEntityRaytrace(
    User user, BoundingBox hitbox, double lastPositionX, double lastPositionY, double lastPositionZ,
    float lastRotationYaw, float rotationYaw, float rotationPitch,
    double expandHitbox, boolean withoutMouseDelayFix, double attackReachDistance, EyeHeights eyes
  ) {
    Raytrace distanceOfResult = entityRaytrace(
      user, hitbox, 0,
      lastPositionX, lastPositionY, lastPositionZ,
      rotationYaw, rotationPitch,
      expandHitbox, EntityRaytraceBlockConstraint.ACCEPT_BLOCKS, attackReachDistance, eyes
    );
    if (withoutMouseDelayFix && distanceOfResult.reach() > attackReachDistance && rotationYaw != lastRotationYaw) {
      // normal
      distanceOfResult = entityRaytrace(
        user, hitbox, 0,
        lastPositionX, lastPositionY, lastPositionZ,
        lastRotationYaw, rotationPitch,
        expandHitbox, EntityRaytraceBlockConstraint.ACCEPT_BLOCKS, attackReachDistance, eyes
      );
    }

    return distanceOfResult;
  }

  /**
   * @param expandBoundingBox should be "0.1f" for a default hitbox
   */
  public static Raytrace blockConstraintEntityRaytrace(
    User user, Entity entity,
    boolean useAlternativePositionY,
    double prevPosX, double prevPosY, double prevPosZ,
    float prevYaw, float pitch,
    double expandBoundingBox
  ) {
    return blockConstraintEntityRaytrace(
      user, entity, useAlternativePositionY,
      prevPosX, prevPosY, prevPosZ,
      prevYaw, pitch, expandBoundingBox, reachDistanceOf(user)
    );
  }

  private static Raytrace blockConstraintEntityRaytrace(
    User user, Entity entity,
    boolean useAlternativePositionY,
    double prevPosX, double prevPosY, double prevPosZ,
    float prevYaw, float pitch,
    double expandBoundingBox, double attackReachDistance
  ) {
    return entityRaytrace(
      user,
      entity.boundingBox(),
      useAlternativePositionY ? (entity.alternativePosition.posY - entity.position.posY) : 0,
      prevPosX, prevPosY, prevPosZ,
      prevYaw, pitch,
      expandBoundingBox,
      EntityRaytraceBlockConstraint.ACCEPT_BLOCKS,
      attackReachDistance
    );
  }

  /**
   * @param expandBoundingBox should be "0.1f" for a default hitbox
   */
  public static Raytrace blockIgnoringEntityRaytrace(
    User user, Entity entity,
    boolean useAlternativePositionY,
    double prevPosX, double prevPosY, double prevPosZ,
    float prevYaw, float pitch,
    double expandBoundingBox
  ) {
    return entityRaytrace(
      user,
      entity.boundingBox(),
      useAlternativePositionY ? (entity.alternativePosition.posY - entity.position.posY) : 0,
      prevPosX, prevPosY, prevPosZ,
      prevYaw, pitch,
      expandBoundingBox,
      EntityRaytraceBlockConstraint.IGNORE_BLOCKS
    );
  }

  /**
   * Takes a entity and returns the range between the player and the entity. (Client side its called "getMouseOver" and
   * is from EntityRenderer.java)
   *
   * @return the raytrace result; {@link Raytrace#missed()} distinguishes a miss from a hit at any legal reach distance
   */
  public static Raytrace entityRaytrace(
    User user,
    BoundingBox entityBoundingBox,
    double alternativeYDifference,
    double prevPosX, double prevPosY, double prevPosZ,
    float prevYaw, float pitch,
    double boundingBoxExpansion,
    EntityRaytraceBlockConstraint rayTraceBlocks
  ) {
    return entityRaytrace(
      user, entityBoundingBox, alternativeYDifference,
      prevPosX, prevPosY, prevPosZ, prevYaw, pitch,
      boundingBoxExpansion, rayTraceBlocks, reachDistanceOf(user)
    );
  }

  public static Raytrace entityRaytrace(
    User user,
    BoundingBox entityBoundingBox,
    double alternativeYDifference,
    double prevPosX, double prevPosY, double prevPosZ,
    float prevYaw, float pitch,
    double boundingBoxExpansion,
    EntityRaytraceBlockConstraint rayTraceBlocks,
    double attackReachDistance
  ) {
    return entityRaytrace(user, entityBoundingBox, alternativeYDifference, prevPosX, prevPosY, prevPosZ,
      prevYaw, pitch, boundingBoxExpansion, rayTraceBlocks, attackReachDistance, new EyeHeights(user, user.meta().movement().pose()));
  }

  private static Raytrace entityRaytrace(
    User user, BoundingBox entityBoundingBox, double alternativeYDifference,
    double prevPosX, double prevPosY, double prevPosZ, float prevYaw, float pitch,
    double boundingBoxExpansion, EntityRaytraceBlockConstraint rayTraceBlocks, double attackReachDistance, EyeHeights eyes
  ) {
    Timings.SERVICE_RAYTRACER_ENTITY.start();
    double traceDistance = Math.max(6.0D, attackReachDistance);
    double lastReach = Raytrace.MISS_DISTANCE;
    RawVector3d lastHitVec = null;
    RawVector3d lastEyeVector = null;

    eyeHeights:
    for (int i = 0; i < eyes.count(); i++) {
      double height = eyes.at(i);
      RawVector3d eyeVector = new RawVector3d(prevPosX, prevPosY + height, prevPosZ);

      for (boolean fastMath : PESSIMISTIC_BOOLEAN_ORDER) {
        if (lastEyeVector == null) {
          lastEyeVector = eyeVector;
        }

        RawVector3d interpolatedLookVec = wrappedVectorForRotation(pitch, prevYaw, fastMath);
        RawVector3d lookVector = eyeVector.addVector(
          interpolatedLookVec.x() * traceDistance,
          interpolatedLookVec.y() * traceDistance,
          interpolatedLookVec.z() * traceDistance
        );
        BoundingBox hitBox = entityBoundingBox.grow(boundingBoxExpansion, boundingBoxExpansion, boundingBoxExpansion);
        if (alternativeYDifference != 0) {
          hitBox = hitBox.addJustMaxY(alternativeYDifference);
        }
        MovingObjectPosition movingObjectPosition = hitBox.calculateIntercept(eyeVector, lookVector);
        if (hitBox.isVecInside(eyeVector)) {
          lastReach = 0;
          lastHitVec = null;
          lastEyeVector = eyeVector;
        } else if (movingObjectPosition != null) {
          double distanceToEntity = eyeVector.distanceTo(movingObjectPosition.hitVec);
          double reach;
          boolean blockRaytrace = false;
          if (rayTraceBlocks == EntityRaytraceBlockConstraint.ACCEPT_BLOCKS) {
            MovingObjectPosition blockMovingPosition = Raytracing.blockRayTrace(user, eyeVector, lookVector);
            double distanceToBlock = blockMovingPosition == null || blockMovingPosition.hitVec == null
              ? Raytrace.MISS_DISTANCE
              : eyeVector.distanceTo(blockMovingPosition.hitVec);
            reach = distanceToBlock < distanceToEntity ? Raytrace.MISS_DISTANCE : distanceToEntity;
            blockRaytrace = true;
          } else {
            reach = distanceToEntity;
          }
          if (reach < lastReach && (reach < attackReachDistance || blockRaytrace)) {
            lastReach = reach;
            lastEyeVector = eyeVector;
            lastHitVec = movingObjectPosition.hitVec;
          }
        }
        if (lastReach < attackReachDistance) {
          break eyeHeights;
        }
      }
    }

    Timings.SERVICE_RAYTRACER_ENTITY.stop();
    return Raytrace.ofNative(lastEyeVector, lastHitVec, lastReach);
  }

  private static RawVector3d wrappedVectorForRotation(float pitch, float prevYaw, boolean fastMath) {
    float var3 = SinusCache.cos(-prevYaw * 0.017453292f - (float) Math.PI, fastMath);
    float var4 = SinusCache.sin(-prevYaw * 0.017453292F - (float) Math.PI, fastMath);
    float var5 = -SinusCache.cos(-pitch * 0.017453292f, fastMath);
    float var6 = SinusCache.sin(-pitch * 0.017453292f, fastMath);
    return new RawVector3d(var4 * var5, var6, var3 * var5);
  }

  public static final class EyeHeights {
    private final float primary, crouching;

    public EyeHeights(User user, Pose pose) {
      MovementMetadata movement = user.meta().movement();
      primary = movement.eyeHeight(pose);
      boolean delayedSneak = pose == Pose.STANDING && user.meta().protocol().delayedSneak() && movement.ticksPast(SNEAKING) <= 2;
      crouching = delayedSneak ? movement.eyeHeight(Pose.CROUCHING) : primary;
    }

    int count() {
      return primary == crouching ? 1 : 2;
    }

    float at(int index) {
      return index == 0 ? primary : crouching;
    }
  }

  public static MovingObjectPosition blockRayTrace(User user, PositionAndRotation origin, Pose pose) {
    return blockRayTrace(user, origin, origin, blockReachDistanceOf(user), user.meta().movement().eyeHeight(pose), 1.0f);
  }

  public static MovingObjectPosition blockRayTrace(
    User user, PositionAndRotation current, PositionAndRotation previous,
    double blockReachDistance, double eyeHeight, float partialTicks
  ) {
    RawVector3d eyes = resolvePositionEyes(current, previous, eyeHeight, partialTicks);
    RawVector3d look = resolveLookVector(current, previous, partialTicks);
    RawVector3d target = eyes.addVector(look.x() * blockReachDistance, look.y() * blockReachDistance, look.z() * blockReachDistance);
    if (user.receives(MessageChannel.DEBUG_HITRAY)) {
      Modules.debugBoxes().showHitRay(user, eyes, target);
      ActionBar.sendActionBar(user.player(), eyes + " " + current.y() + " " + user.meta().movement().rotationPitch);
    }
    return blockRayTrace(user, eyes, target);
  }

  public static MovingObjectPosition blockRayTrace(User user, RawVector3d eyes, RawVector3d target) {
    try {
      Timings.SERVICE_RAYTRACER_BLOCK.start();
      return RAYTRACER.raytrace(user, eyes, target);
    } finally {
      Timings.SERVICE_RAYTRACER_BLOCK.stop();
    }
  }

  public static RawVector3d resolvePositionEyes(PositionAndRotation current, PositionAndRotation previous, double eyeHeight, float partialTicks) {
    double posX = current.x();
    double posY = current.y();
    double posZ = current.z();
    if (partialTicks == 1.0f) {
      return new RawVector3d(posX, posY + eyeHeight, posZ);
    }
    double prevPosX = previous.x();
    double prevPosY = previous.y();
    double prevPosZ = previous.z();
    double d0 = prevPosX + (posX - prevPosX) * partialTicks;
    double d2 = prevPosY + (posY - prevPosY) * partialTicks + eyeHeight;
    double d3 = prevPosZ + (posZ - prevPosZ) * partialTicks;
    return new RawVector3d(d0, d2, d3);
  }

  private static RawVector3d resolveLookVector(PositionAndRotation current, PositionAndRotation previous, float partialTicks) {
    float rotationYawHead = current.yaw();
    float rotationPitch = current.pitch();
    if (partialTicks == 1.0f) {
      return resolveVectorForRotation(rotationPitch, rotationYawHead);
    }
    float prevRotationYawHead = previous.yaw();
    float prevRotationPitch = previous.pitch();
    float f = prevRotationPitch + (rotationPitch - prevRotationPitch) * partialTicks;
    float f2 = prevRotationYawHead + (rotationYawHead - prevRotationYawHead) * partialTicks;
    return resolveVectorForRotation(f, f2);
  }

  private static RawVector3d resolveVectorForRotation(float pitch, float yaw) {
    float f = SinusCache.cos(-yaw * 0.017453292f - 3.1415927f, false);
    float f2 = SinusCache.sin(-yaw * 0.017453292f - 3.1415927f, false);
    float f3 = -SinusCache.cos(-pitch * 0.017453292f, false);
    float f4 = SinusCache.sin(-pitch * 0.017453292f, false);
    return new RawVector3d(f2 * f3, f4, f * f3);
  }
}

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

package de.jpx3.intave.module.tracker.entity;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.math.SinusCache;
import de.jpx3.intave.share.ClientMath;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.meta.LivingAttributes;
import de.jpx3.intave.version.ProtocolVersions;

import java.util.UUID;

abstract class MountEntity extends Entity implements Mountable {
  final int protocol;
  final LivingAttributes attributes;
  boolean onGround;
  private @Nullable Motion idleMotion;
  private boolean noGravity;
  private boolean saddled;
  private int movesSinceControlChange;
  private volatile int pendingTeleports;

  MountEntity(int entityId, EntityTypeData type, @Nullable UUID uuid, int protocol) {
    super(entityId, type, false, uuid, null);
    this.protocol = protocol;
    attributes = new LivingAttributes(protocol);
    attributes.setupAttributes();
  }

  @Override
  public @Nullable MountInterpolation boardingInterpolation() {
    return MountInterpolation.supported(protocol) ? boardingPath() : null;
  }

  void noteGround(boolean onGround) {
    this.onGround = onGround;
  }

  void setIdleMotion(Motion motion) {
    idleMotion = motion.copy();
  }

  void tickIdleMotion(boolean wasInterpolating) {
    if (idleMotion == null) {
      return;
    }
    // From 26.3 the client finishes interpolation before deciding whether to damp velocity.
    boolean interpolating = protocol >= ProtocolVersions.VER_26_3 ? isInterpolating() : wasInterpolating;
    if (!interpolating) {
      idleMotion.multiply(0.98D);
    }
    if (Math.abs(idleMotion.motionX) < 0.003D) {
      idleMotion.motionX = 0;
    }
    if (Math.abs(idleMotion.motionY) < 0.003D) {
      idleMotion.motionY = 0;
    }
    if (Math.abs(idleMotion.motionZ) < 0.003D) {
      idleMotion.motionZ = 0;
    }
    if (idleMotion.lengthSquared() == 0.0D) {
      idleMotion = null;
    }
  }

  @Override
  public Motion boardingMotion() {
    return idleMotion == null ? Motion.newEmpty() : idleMotion.copy();
  }

  @Override
  public boolean boardingOnGround() {
    return onGround;
  }

  @Override
  public LivingAttributes attributes() {
    return attributes;
  }

  @Override
  public Motion riddenInput(SimulationEnvironment environment, float strafe, float forward) {
    return new Motion(strafe * 0.5F, 0.0D, forward <= 0.0F ? forward * 0.25F : forward);
  }

  Motion lookInput(float strafe, float forward, float pitch, boolean ascending) {
    float up = 0.0F;
    if (forward != 0.0F) {
      float radians = pitch * (float) (Math.PI / 180.0D);
      float direction = forward < 0.0F ? -0.5F : 1.0F;
      forward = SinusCache.modernCos(radians, false) * direction;
      up = -SinusCache.modernSin(radians, false) * direction;
    }
    if (ascending) {
      up += 0.5F;
    }
    return new Motion(strafe, up, forward);
  }

  Position driverSeat(Position position, float yaw, Pose pose, float riderScale, double height, double forward) {
    double riderOffset = pose == Pose.STANDING || pose == Pose.CROUCHING ? 0.6D * riderScale : 0.0D;
    float angle = -yaw * (float) (Math.PI / 180.0D);
    return position.add(forward * ClientMath.sin(angle), height - riderOffset, forward * ClientMath.cos(angle));
  }

  @Override
  public void setSaddled(boolean saddled) {
    if (this.saddled != saddled) {
      this.saddled = saddled;
      resetControl();
    }
  }

  @Override
  public synchronized void beginTeleport() {
    pendingTeleports++;
  }

  @Override
  public synchronized void confirmTeleport() {
    movesSinceControlChange = 0;
    pendingTeleports--;
  }

  // A driven living entity interpolates the server's target over three moves.
  int settlingMoves() {
    return 3;
  }

  @Override
  public boolean hasStableControl() {
    return saddled && pendingTeleports == 0 && movesSinceControlChange >= settlingMoves();
  }

  @Override
  public void setNoGravity(boolean noGravity) {
    this.noGravity = noGravity;
  }

  @Override
  public boolean noGravity() {
    return noGravity;
  }

  @Override
  public void finishMove(boolean startedOnGround, boolean landed) {
    idleMotion = null;
    onGround = landed;
    if (saddled && pendingTeleports == 0 && movesSinceControlChange < settlingMoves()) {
      movesSinceControlChange++;
    }
  }

  @Override
  public void resetControl() {
    movesSinceControlChange = 0;
  }
}

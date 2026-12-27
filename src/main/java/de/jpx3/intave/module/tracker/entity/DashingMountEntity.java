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
import de.jpx3.intave.entity.type.EntityTypeData;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

abstract class DashingMountEntity extends MountEntity {
  private final int cooldownTicks;
  private int dashCooldown;
  private int releasedJump = -1;
  private float pendingCharge;
  private boolean dashing;

  DashingMountEntity(int entityId, EntityTypeData type, @Nullable UUID uuid, int protocol, int cooldownTicks) {
    super(entityId, type, uuid, protocol);
    this.cooldownTicks = cooldownTicks;
  }

  abstract boolean canDash(boolean grounded);

  @Override
  public void onRiderJump(int percent, boolean cancelled) {
    if (!cancelled) {
      releasedJump = Math.max(0, percent);
    }
  }

  @Override
  public float jumpCharge(boolean grounded) {
    return canDash(grounded) ? pendingCharge : 0.0F;
  }

  boolean coolingDown() {
    return dashCooldown > 0;
  }

  void syncDashing(boolean value) {
    if (value != dashing && ticksAlive > 0 && !coolingDown()) {
      dashCooldown = cooldownTicks;
    }
    dashing = value;
  }

  private void tickCooldown() {
    if (dashCooldown > 0) {
      dashCooldown--;
    }
  }

  @Override
  void tickIdleMotion(boolean wasInterpolating) {
    super.tickIdleMotion(wasInterpolating);
    tickCooldown();
  }

  @Override
  public void finishMove(boolean startedOnGround, boolean landed) {
    if (canDash(startedOnGround)) {
      if (pendingCharge > 0.0F) {
        dashCooldown = cooldownTicks;
        dashing = true;
      }
      pendingCharge = 0.0F;
    }
    tickCooldown();
    // The local player releases the jump after the mount has already travelled this tick.
    if (releasedJump >= 0 && !coolingDown() && canDash(landed)) {
      pendingCharge = releasedJump >= 90 ? 1.0F : 0.4F + 0.4F * releasedJump / 90.0F;
    }
    releasedJump = -1;
    super.finishMove(startedOnGround, landed);
  }

  @Override
  public void resetControl() {
    super.resetControl();
    pendingCharge = 0.0F;
    releasedJump = -1;
  }

  @Override
  public float waterSlowdown() {
    return 0.8F;
  }

  @Override
  public List<Double> recordedState() {
    return Arrays.asList((double) releasedJump, (double) pendingCharge, (double) dashCooldown,
      0.0D, 0.0D, 0.0D, 0.0D, 0.0D, onGround ? 1.0D : 0.0D, 0.0D);
  }

  @Override
  public void restoreRecordedState(List<Double> state, boolean refusesSteering) {
    if (state.size() < 9) {
      throw new IllegalArgumentException("Incomplete dash state");
    }
    releasedJump = state.get(0).intValue();
    pendingCharge = state.get(1).floatValue();
    dashCooldown = state.get(2).intValue();
    onGround = state.get(8) != 0.0D;
  }
}

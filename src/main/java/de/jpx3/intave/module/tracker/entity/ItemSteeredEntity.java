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
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.player.inventory.PlayerInventory;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.version.ProtocolVersions;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

public abstract class ItemSteeredEntity extends MountEntity {
  private final MinecraftKey steeringItem;
  private int boostTime;
  private int boostDuration;
  private boolean noAi;
  private volatile int pendingBoosts;

  ItemSteeredEntity(int id, EntityTypeData type, @Nullable UUID uuid, int protocol, MinecraftKey steeringItem, double speed) {
    super(id, type, uuid, protocol);
    this.steeringItem = steeringItem;
    attributes.define(AttributeType.MOVEMENT_SPEED, speed);
    attributes.define(AttributeType.JUMP_STRENGTH, 0.42F);
    attributes.define(AttributeType.STEP_HEIGHT, 0.6D);
  }

  @Override
  public Motion riddenInput(SimulationEnvironment environment, float strafe, float forward) {
    return new Motion(0.0D, 0.0D, 1.0D);
  }

  @Override
  public boolean canSteer(PlayerInventory inventory) {
    return inventory.holdsConfirmedItem(steeringItem);
  }

  @Override
  public boolean hasStableControl() {
    return !noAi && pendingBoosts == 0 && vehicle() == null && super.hasStableControl();
  }

  void setNoAi(boolean noAi) {
    if (this.noAi != noAi) {
      this.noAi = noAi;
      resetControl();
    }
  }

  synchronized void beginBoost() {
    pendingBoosts++;
  }

  synchronized void confirmBoost(int duration) {
    boostTime = 0;
    boostDuration = duration;
    resetControl();
    pendingBoosts--;
  }

  // ItemBasedSteering increments the clock before computing speed. Only a committed move advances it.
  final float boostFactor() {
    if (boostDuration <= 0 || boostTime > boostDuration) {
      return 1.0F;
    }
    float angle = (float) (boostTime + 1) / boostDuration * (float) Math.PI;
    float sine = protocol >= ProtocolVersions.VER_1_21_11
      ? SinusCache.modernSin(angle, protocol >= ProtocolVersions.VER_26_4) : SinusCache.sin(angle, false);
    return 1.0F + 1.15F * sine;
  }

  @Override
  public abstract float riddenSpeed(User user, SimulationEnvironment environment);

  @Override
  public void finishMove(boolean startedOnGround, boolean landed) {
    super.finishMove(startedOnGround, landed);
    if (boostDuration > 0 && boostTime <= boostDuration) {
      boostTime++;
    }
  }

  @Override
  public boolean floats() {
    return false;
  }

  @Override
  public float waterSlowdown() {
    return 0.8F;
  }

  @Override
  public boolean refusesSteering() {
    return false;
  }

  @Override
  public float jumpCharge(boolean grounded) {
    return 0.0F;
  }

  @Override
  public void onRiderJump(int percent, boolean cancelled) {
    // These mounts have no charged jump.
  }

  @Override
  public @Nullable Position riderPosition(Position position, float yaw, Pose pose, float scale) {
    return null;
  }

  @Override
  public List<Double> recordedState() {
    return Arrays.asList(-1.0D, 0.0D, 0.0D, (double) boostTime, (double) boostDuration,
      0.0D, 0.0D, 0.0D, onGround ? 1.0D : 0.0D, 0.0D);
  }

  @Override
  public void restoreRecordedState(List<Double> state, boolean refusesSteering) {
    if (state.size() < 9) {
      throw new IllegalArgumentException("Incomplete steering state");
    }
    boostTime = state.get(3).intValue();
    boostDuration = state.get(4).intValue();
    onGround = state.get(8) != 0.0D;
  }
}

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
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.player.inventory.PlayerInventory;
import de.jpx3.intave.share.ClientMath;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

public final class HappyGhastEntity extends MountEntity {
  private boolean staysStill;

  HappyGhastEntity(int entityId, EntityTypeData type, @Nullable UUID uuid, int protocol) {
    super(entityId, type, uuid, protocol);
    attributes.define(AttributeType.MOVEMENT_SPEED, 0.05D);
    attributes.define(AttributeType.FLYING_SPEED, 0.05D);
  }

  public double flyingSpeed() {
    return Math.max(0.0D, Math.min(1024.0D, attributes.attributeValue(AttributeType.FLYING_SPEED)));
  }

  void setStaysStill(boolean value) {
    if (staysStill != value) {
      staysStill = value;
      resetControl();
    }
  }

  @Override
  public float interpolatingYaw(float reportedYaw, float riderYaw) {
    return reportedYaw + ClientMath.wrapAngleTo180_float(riderYaw - reportedYaw) * 0.08F;
  }

  @Override
  public Motion riddenInput(SimulationEnvironment environment, float strafe, float forward) {
    if (staysStill) {
      return Motion.newEmpty();
    }
    boolean ascending = environment.user().meta().movement().mountInput().jumpKey();
    return lookInput(strafe, forward, environment.rotationPitch(), ascending).multiply(3.9F * flyingSpeed());
  }

  @Override
  public boolean canSteer(PlayerInventory inventory) {
    return !staysStill;
  }

  @Override
  public boolean refusesSteering() {
    return staysStill;
  }

  @Override
  public boolean applyTravelDrag(Motion motion, boolean inWater, boolean inLava) {
    motion.multiply(inWater ? 0.8F : inLava ? 0.5D : 0.91F);
    return true;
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
  public float jumpCharge(boolean grounded) {
    return 0.0F;
  }

  @Override
  public void onRiderJump(int percent, boolean cancelled) {
    // Flight reads the held jump key instead of a release packet.
  }

  @Override
  public Position riderPosition(Position position, float yaw, Pose pose, float scale) {
    return driverSeat(position, yaw, pose, scale, 4.0D * attributes.scale(), 1.7D * attributes.scale());
  }

  @Override
  public List<Double> recordedState() {
    return Arrays.asList(-1.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D, onGround ? 1.0D : 0.0D, 0.0D);
  }

  @Override
  public void restoreRecordedState(List<Double> state, boolean refusesSteering) {
    if (state.size() < 9) {
      throw new IllegalArgumentException("Incomplete flight state");
    }
    staysStill = refusesSteering;
    onGround = state.get(8) != 0.0D;
  }
}

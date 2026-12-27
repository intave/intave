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
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;

import java.util.List;
import java.util.UUID;

public final class CamelEntity extends DashingMountEntity {
  private long gameTime;
  private long lastPoseChange;
  private boolean timeKnown;

  CamelEntity(int entityId, EntityTypeData type, @Nullable UUID uuid, int protocol) {
    super(entityId, type, uuid, protocol, 55);
    attributes.define(AttributeType.MOVEMENT_SPEED, 0.09F);
    attributes.define(AttributeType.JUMP_STRENGTH, 0.42F);
    attributes.define(AttributeType.STEP_HEIGHT, 1.5D);
  }

  public void setGameTime(long gameTime) {
    this.gameTime = gameTime;
    timeKnown = true;
  }

  void setLastPoseChange(long tick) {
    if (lastPoseChange != tick) {
      lastPoseChange = tick;
      resetControl();
    }
  }

  private boolean sitting() {
    return lastPoseChange < 0;
  }

  private long poseTime() {
    return gameTime - Math.abs(lastPoseChange);
  }

  private boolean changingPose() {
    return timeKnown && poseTime() < (sitting() ? 40 : 52);
  }

  @Override
  public Motion riddenInput(SimulationEnvironment environment, float strafe, float forward) {
    return refusesSteering() ? Motion.newEmpty() : super.riddenInput(environment, strafe, forward);
  }

  @Override
  public void applyRiderJump(SimulationEnvironment environment, Motion motion, float charge, float sine, float cosine, double forward) {
    double push = 22.2222F * charge * attributes.movementSpeed() * environment.blockSpeedFactor();
    motion.motionX -= sine * push;
    motion.motionY += 1.4285F * charge * environment.jumpMotion();
    motion.motionZ += cosine * push;
  }

  @Override
  public boolean refusesSteering() {
    return sitting() || changingPose();
  }

  @Override
  public boolean hasStableControl() {
    return timeKnown && !refusesSteering() && super.hasStableControl();
  }

  public void updatePoseAfterInput(boolean forward, boolean inWater) {
    if (timeKnown && sitting()) {
      if (forward && !changingPose()) {
        setLastPoseChange(gameTime);
      } else if (inWater) {
        setLastPoseChange(Math.max(0L, gameTime - 53L));
      }
    }
  }

  @Override
  public void finishMove(boolean startedOnGround, boolean landed) {
    super.finishMove(startedOnGround, landed);
    gameTime++;
  }

  @Override
  boolean canDash(boolean grounded) {
    return grounded && !refusesSteering();
  }

  @Override
  public boolean floats() {
    return true;
  }

  @Override
  public float riddenSpeed(User user, SimulationEnvironment environment) {
    boolean resting = coolingDown() || jumpCharge(environment.lastOnGround()) > 0.0F;
    return (float) attributes.movementSpeed() + (environment.isSprinting() && !resting ? 0.1F : 0.0F);
  }

  @Override
  public Position riderPosition(Position position, float yaw, Pose pose, float scale) {
    float size = (float) attributes.scale();
    float drop = size * 1.43F - size * 0.2F;
    float lowered = sitting() ? 1.0F : 0.0F;
    if (changingPose()) {
      float time = Math.max(0L, poseTime());
      if (sitting()) {
        lowered = time < 28 ? 0.5F * time / 28 : 0.5F + 0.5F * (time - 28) / 12;
      } else {
        lowered = time < 24 ? 1.0F - 0.6F * time / 24 : 0.4F - 0.4F * (time - 24) / 28;
      }
    }
    return driverSeat(position, yaw, pose, scale, 2.375F * size - 0.375D - drop * lowered, 0.5F * size);
  }

  @Override
  public List<Double> recordedState() {
    List<Double> state = super.recordedState();
    state.set(5, (double) gameTime);
    state.set(6, (double) lastPoseChange);
    return state;
  }

  @Override
  public void restoreRecordedState(List<Double> state, boolean refusesSteering) {
    super.restoreRecordedState(state, refusesSteering);
    setGameTime(state.get(5).longValue());
    lastPoseChange = state.get(6).longValue();
  }
}

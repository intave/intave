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
import de.jpx3.intave.player.inventory.PlayerInventory;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.LivingAttributes;

import java.util.List;

public interface Mountable {
  LivingAttributes attributes();

  @Nullable MountInterpolation boardingInterpolation();

  Motion boardingMotion();

  boolean boardingOnGround();

  default float interpolatingYaw(float reportedYaw, float riderYaw) {
    return riderYaw;
  }

  Motion riddenInput(SimulationEnvironment environment, float strafe, float forward);

  default void applyRiderJump(SimulationEnvironment environment, Motion motion, float charge, float sine, float cosine, double forward) {
    // Only mounts with a charged jump or dash change their velocity here.
  }

  default float riddenSpeed(User user, SimulationEnvironment environment) {
    return (float) attributes().movementSpeed();
  }

  default boolean applyTravelDrag(Motion motion, boolean inWater, boolean inLava) {
    return false;
  }

  default boolean isPushedByFluids() {
    return true;
  }

  boolean floats();

  float waterSlowdown();

  boolean noGravity();

  void setNoGravity(boolean noGravity);

  void setSaddled(boolean saddled);

  default boolean canSteer(PlayerInventory inventory) {
    return true;
  }

  boolean hasStableControl();

  void resetControl();

  void beginTeleport();

  void confirmTeleport();

  boolean refusesSteering();

  float jumpCharge(boolean grounded);

  void onRiderJump(int percent, boolean cancelled);

  @Nullable Position riderPosition(Position position, float yaw, Pose pose, float scale);

  void finishMove(boolean startedOnGround, boolean landed);

  List<Double> recordedState();

  void restoreRecordedState(List<Double> state, boolean refusesSteering);
}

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
import de.jpx3.intave.entity.type.RideableEntityType;
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.share.ClientMath;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;

import java.util.UUID;

public final class NautilusEntity extends DashingMountEntity {
  NautilusEntity(int entityId, EntityTypeData type, @Nullable UUID uuid, int protocol) {
    super(entityId, type, uuid, protocol, 40);
    attributes.define(AttributeType.MOVEMENT_SPEED, type.rideableType() == RideableEntityType.ZOMBIE_NAUTILUS ? 1.1F : 1.0D);
  }

  @Override
  public float interpolatingYaw(float reportedYaw, float riderYaw) {
    return reportedYaw + ClientMath.wrapAngleTo180_float(riderYaw - reportedYaw) * 0.5F;
  }

  @Override
  public Motion riddenInput(SimulationEnvironment environment, float strafe, float forward) {
    return lookInput(strafe, forward, environment.rotationPitch(), false);
  }

  @Override
  public void applyRiderJump(SimulationEnvironment environment, Motion motion, float charge, float sine, float cosine, double forward) {
    double push = (environment.inWater() ? 1.2F : 0.5F) * charge
      * attributes.movementSpeed() * environment.blockSpeedFactor();
    motion.add(environment.lookVector().scale(push).toMotion());
  }

  @Override
  public boolean refusesSteering() {
    return false;
  }

  @Override
  boolean canDash(boolean grounded) {
    return true;
  }

  @Override
  public boolean isPushedByFluids() {
    return false;
  }

  @Override
  public boolean applyTravelDrag(Motion motion, boolean inWater, boolean inLava) {
    if (!inWater) {
      return false;
    }
    motion.multiply(0.9D);
    return true;
  }

  @Override
  public boolean floats() {
    return false;
  }

  @Override
  public float riddenSpeed(User user, SimulationEnvironment environment) {
    return (environment.inWater() ? 0.0325F : 0.02F) * (float) attributes.movementSpeed();
  }

  @Override
  public Position riderPosition(Position position, float yaw, Pose pose, float scale) {
    return driverSeat(position, yaw, pose, scale, 1.1375F * (float) attributes.scale(), 0.0D);
  }
}

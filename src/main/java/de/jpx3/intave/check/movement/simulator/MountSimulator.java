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

package de.jpx3.intave.check.movement.simulator;

import de.jpx3.intave.block.collision.modifier.LavaCollisionModifier;
import de.jpx3.intave.check.movement.config.MovementConfiguration;
import de.jpx3.intave.check.movement.environment.MovementCharacteristics;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.math.SinusCache;
import de.jpx3.intave.module.tracker.entity.CamelEntity;
import de.jpx3.intave.module.tracker.entity.HappyGhastEntity;
import de.jpx3.intave.module.tracker.entity.ItemSteeredEntity;
import de.jpx3.intave.module.tracker.entity.MountInterpolation;
import de.jpx3.intave.module.tracker.entity.Mountable;
import de.jpx3.intave.module.tracker.entity.NautilusEntity;
import de.jpx3.intave.module.tracker.entity.StriderEntity;
import de.jpx3.intave.player.collider.Colliders;
import de.jpx3.intave.player.collider.complex.SimulationResult;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.ClientMath;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.version.ProtocolVersions;

final class MountSimulator extends BaseSimulator {
  @Override
  public Motion simulatePreTick(User user, Motion baseMotion, SimulationEnvironment environment) {
    Motion motion = baseMotion.copy();
    MountInterpolation path = environment.mountInterpolation();
    if (path == null) {
      updateAquatics(user, motion, environment, false);
    } else {
      // Before 26.3 LivingEntity.aiStep interpolates after the base tick samples fluids.
      boolean beforeBaseTick = user.protocolVersion() >= ProtocolVersions.VER_26_3;
      MountInterpolation step = beforeBaseTick ? path.step(user, environment) : path;
      Position fluidPosition = step.position();
      environment.setBoundingBox(BoundingBox.fromPosition(user, environment, fluidPosition));
      SimulationEnvironment travel = environment.mountTravelView(fluidPosition, fluidPosition);
      updateAquatics(user, motion, travel, false);
      travel.commitTo(environment);
      if (!beforeBaseTick) {
        step = path.step(user, environment);
        environment.setBoundingBox(BoundingBox.fromPosition(user, environment, step.position()));
      }
      environment.setMountInterpolation(step);
    }
    double smallest = environment.resetMotion();
    if (Math.abs(motion.motionX) < smallest) {
      motion.motionX = 0.0D;
    }
    if (Math.abs(motion.motionY) < smallest) {
      motion.motionY = 0.0D;
    }
    if (Math.abs(motion.motionZ) < smallest) {
      motion.motionZ = 0.0D;
    }
    return motion;
  }

  @Override
  public Simulation simulateTick(
    User user, Motion baseMotion, SimulationEnvironment environment, MovementConfiguration configuration
  ) {
    Mountable mount = environment.mount();
    Motion motion = baseMotion.copy();
    MountInterpolation step = environment.mountInterpolation();
    Position reportedStart = null;
    if (step != null) {
      reportedStart = environment.verifiedLastPosition();
      environment = environment.mountTravelView(step.position(), step.position());
    }
    int protocol = user.protocolVersion();
    boolean reportsTargetRotation = protocol >= ProtocolVersions.VER_1_21_5 && step != null && step.active();
    float yaw = user.meta().movement().vehicleYaw();
    if (reportsTargetRotation) {
      yaw = mount.interpolatingYaw(yaw, environment.rotationYaw());
    }
    float radians = yaw * (float) (Math.PI / 180.0D);
    float sine = protocol >= ProtocolVersions.VER_1_21_11
      ? SinusCache.modernSin(radians, protocol >= ProtocolVersions.VER_26_4) : SinusCache.sin(radians, false);
    float cosine = protocol >= ProtocolVersions.VER_1_21_11
      ? SinusCache.modernCos(radians, protocol >= ProtocolVersions.VER_26_4) : SinusCache.cos(radians, false);
    boolean diagonal = configuration.forward() != 0 && configuration.strafe() != 0;
    float pressed = diagonal && protocol >= ProtocolVersions.VER_1_21_5
      ? 0.70710677F : user.meta().movement().mountKeyStrength();
    Motion input = mount.riddenInput(environment, configuration.strafe() * pressed, configuration.forward() * pressed);
    float charge = mount.jumpCharge(environment.lastOnGround());
    if (charge > 0.0F) {
      mount.applyRiderJump(environment, motion, charge, sine, cosine, input.motionZ);
    }
    if (mount instanceof CamelEntity && mount.refusesSteering() && environment.lastOnGround()) {
      motion.motionX = 0.0D;
      motion.motionZ = 0.0D;
    }
    double length = input.lengthSquared();
    if (length >= 1.0E-7D) {
      float acceleration = acceleration(user, environment, mount);
      double factor = length > 1.0D ? acceleration / Math.sqrt(length) : acceleration;
      double x = input.motionX * factor;
      double z = input.motionZ * factor;
      motion.motionX += x * cosine - z * sine;
      motion.motionY += input.motionY * factor;
      motion.motionZ += z * cosine + x * sine;
    }
    if ((mount instanceof ItemSteeredEntity || mount instanceof NautilusEntity)
      && !environment.inWater() && (!environment.inLava() || mount instanceof StriderEntity)
      && MovementCharacteristics.onClimbable(user, environment.verifiedLastPositionX(), environment.travelStartY(), environment.verifiedLastPositionZ())) {
      motion.motionX = ClientMath.clamp_double(motion.motionX, -0.15F, 0.15F);
      motion.motionZ = ClientMath.clamp_double(motion.motionZ, -0.15F, 0.15F);
      motion.motionY = Math.max(motion.motionY, -0.15F);
    }
    SimulationResult result = Colliders.collision(user, environment, motion, environment.inWeb(),
      environment.verifiedLastPositionX(), environment.verifiedLastPositionY(), environment.verifiedLastPositionZ());
    if (step != null) {
      Position reported = step.active() ? step.target() : step.position().add(result.offsetMotion());
      result = result.withReportedOffset(reportedStart.motionTo(reported));
    }
    return Simulation.of(user, configuration, environment, result);
  }

  private float acceleration(User user, SimulationEnvironment environment, Mountable mount) {
    if (mount instanceof HappyGhastEntity) {
      return (float) ((HappyGhastEntity) mount).flyingSpeed() * 5.0F / 3.0F;
    }
    float speed = mount.riddenSpeed(user, environment);
    if (environment.inWater() && mount instanceof NautilusEntity) {
      return speed;
    }
    if (environment.inWater()) {
      return interpolatedWaterFriction(user, environment, 0.02F, speed);
    }
    if (environment.inLava() && !(mount instanceof StriderEntity)) {
      return 0.02F;
    }
    return environment.lastOnGround()
      ? MovementCharacteristics.groundAcceleration(user, environment, speed,
        environment.verifiedLastPositionX(), environment.verifiedLastPositionY(), environment.verifiedLastPositionZ())
      : speed * 0.1F;
  }

  @Override
  public Motion simulateAfterTick(
    User user, SimulationEnvironment environment, MovementConfiguration configuration, Position position, Motion motion
  ) {
    MountInterpolation step = environment.mountInterpolation();
    if (step == null) {
      return finishTravel(user, environment, configuration, position, motion);
    }
    SimulationResult result = environment.simulationResult();
    Position end = step.active() ? step.position().add(result.travelOffset()) : position;
    SimulationEnvironment travel = environment.mountTravelView(step.position(), end);
    Motion velocity = finishTravel(user, travel, configuration, end, result.actualMotion().copy());
    travel.commitTo(environment);
    environment.setMountInterpolation(step.afterTravel(end));
    return velocity;
  }

  private Motion finishTravel(
    User user, SimulationEnvironment environment, MovementConfiguration configuration, Position position, Motion motion
  ) {
    boolean floats = environment.mount().floats() && environment.inWater()
      && user.fluidflow().fluidDepthAt(user, environment.boundingBox()) > 0.4D;
    boolean striderInLava = environment.mount() instanceof StriderEntity && environment.inLava();
    Motion velocity = super.simulateAfterTick(user, environment, configuration, position, motion);
    if (floats) {
      velocity.motionY += 0.04F;
    }
    if (striderInLava && LavaCollisionModifier.floatStrider(user, position, velocity)) {
      environment.setOnGround(true);
    }
    return velocity;
  }

  @Override
  public float stepHeight(User user) {
    return Math.max(1.0F, (float) user.meta().movement().body().stepHeight());
  }
}

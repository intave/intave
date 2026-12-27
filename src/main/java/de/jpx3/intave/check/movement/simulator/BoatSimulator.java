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

import de.jpx3.intave.block.access.VolatileBlockAccess;
import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.fluid.Fluids;
import de.jpx3.intave.block.physics.BlockProperties;
import de.jpx3.intave.check.movement.config.MovementConfiguration;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.diagnostic.timings.Timings;
import de.jpx3.intave.math.SinusCache;
import de.jpx3.intave.player.collider.Colliders;
import de.jpx3.intave.player.collider.complex.SimulationResult;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Input;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;
import org.bukkit.Material;

import javax.annotation.Nullable;

import static de.jpx3.intave.share.ClientMath.ceil;
import static de.jpx3.intave.share.ClientMath.floor;
import static de.jpx3.intave.version.ProtocolVersions.*;

public final class BoatSimulator extends BaseSimulator {
  private static final double MOVE_THRESHOLD_SQUARED = 1.0E-7;

  @Override
  protected void simulateMotionClamp(User user, Motion baseMotion, SimulationEnvironment environment) {
    // Boats never run the small-velocity clamp in LivingEntity.aiStep.
  }

  @Override
  public Motion simulatePreTick(
    User user, Motion baseMotion,
    SimulationEnvironment environment
  ) {
    Motion motion = super.simulatePreTick(user, baseMotion, environment);
    Status previousBoatStatus = environment.boatStatus();
    Status boatStatus = boatStatus(user, environment);
    if (previousBoatStatus == Status.IN_AIR && boatStatus != Status.IN_AIR && boatStatus != Status.ON_LAND) {
      boatStatus = Status.IN_WATER;
      environment.setBoatWaterLevel(environment.boundingBox().maxY);
    }
    environment.setPreviousBoatStatus(previousBoatStatus);
    environment.setBoatStatus(boatStatus);
    return motion;
  }

  @Override
  public Simulation simulateTick(
    User user, Motion motion,
    SimulationEnvironment environment,
    MovementConfiguration configuration
  ) {
    Timings.CHECK_PHYSICS_SIMULATOR.start();
    Timings.CHECK_PHYSICS_SIMULATOR_BOAT.start();

    double waterEntryOffset = 0;
    if (enteringWater(environment)) {
      waterEntryOffset = enterWater(user, environment, motion);
    } else {
      updateMotion(user, environment, motion);
    }
    controlBoat(user, configuration, motion);
    SimulationResult collision = Colliders.collision(
      user, environment, motion, environment.inWeb(),
      environment.verifiedLastPositionX(), environment.verifiedLastPositionY() + waterEntryOffset, environment.verifiedLastPositionZ()
    );
    if (skipsPositionUpdate(user, collision)) {
      collision = collision.withoutDisplacement();
    }
    if (waterEntryOffset != 0) {
      collision = collision.withVerticalOffset(waterEntryOffset);
    }

    Timings.CHECK_PHYSICS_SIMULATOR_BOAT.stop();
    Timings.CHECK_PHYSICS_SIMULATOR.stop();
    return Simulation.of(user, configuration, environment, collision);
  }

  private boolean skipsPositionUpdate(User user, SimulationResult result) {
    if (user.protocolVersion() < VER_1_14 || !result.isValid()) {
      return false;
    }
    double travelSquared = result.travelOffset().lengthSquared();
    if (travelSquared == 0 || travelSquared > MOVE_THRESHOLD_SQUARED) {
      return false;
    }
    // Since 1.21.2 Entity.move keeps tiny moves unless a collision removed enough travel.
    if (user.protocolVersion() < VER_1_21_2) {
      return true;
    }
    Motion attempted = result.intermittentResult();
    return attempted != null && attempted.lengthSquared() - travelSquared >= MOVE_THRESHOLD_SQUARED;
  }

  private Status boatStatus(User user, SimulationEnvironment environment) {
    Status boatStatus = this.underwaterStatus(user, environment);
    if (boatStatus != null) {
      environment.setBoatWaterLevel(environment.boundingBox().maxY);
      return boatStatus;
    } else if (this.checkInWater(user, environment)) {
      return Status.IN_WATER;
    } else {
      float glide = boatGlide(user, environment.boundingBox());
      environment.setBoatGlide(glide);
      return glide > 0.0F ? Status.ON_LAND : Status.IN_AIR;
    }
  }

  private boolean checkInWater(User user, SimulationEnvironment environment) {
    BoundingBox boundingBox = environment.boundingBox();
    int minX = floor(boundingBox.minX);
    int maxX = ceil(boundingBox.maxX);
    int minY = floor(boundingBox.minY);
    int maxY = ceil(boundingBox.minY + 0.001D);
    int minZ = floor(boundingBox.minZ);
    int maxZ = ceil(boundingBox.maxZ);
    boolean inWater = false;
    // Since 1.17 the client can sample a surface below zero. Double.MIN_VALUE is positive.
    double waterLevel = user.meta().protocol().cavesAndCliffsUpdate() ? -Double.MAX_VALUE : Double.MIN_VALUE;
    for (int x = minX; x < maxX; ++x) {
      for (int y = minY; y < maxY; ++y) {
        for (int z = minZ; z < maxZ; ++z) {
          Fluid fluid = Fluids.fluidAt(user, x, y, z);
          if (fluid.isOfWater()) {
            float surface = y + fluid.height();
            waterLevel = Math.max(surface, waterLevel);
            inWater |= boundingBox.minY < surface;
          }
        }
      }
    }
    environment.setBoatWaterLevel(waterLevel);
    return inWater;
  }

  @Nullable
  private Status underwaterStatus(User user, SimulationEnvironment environment) {
    BoundingBox boundingBox = environment.boundingBox();
    double d0 = boundingBox.maxY + 0.001D;
    int minX = floor(boundingBox.minX);
    int maxX = ceil(boundingBox.maxX);
    int minY = floor(boundingBox.maxY);
    int maxY = ceil(d0);
    int minZ = floor(boundingBox.minZ);
    int maxZ = ceil(boundingBox.maxZ);
    boolean flag = false;
    for (int x = minX; x < maxX; ++x) {
      for (int y = minY; y < maxY; ++y) {
        for (int z = minZ; z < maxZ; ++z) {
          Fluid fluid = Fluids.fluidAt(user, x, y, z);
          if (fluid.isOfWater() && d0 < (double) ((float) y + fluid.height())) {
            if (!fluid.isSource()) {
              return Status.UNDER_FLOWING_WATER;
            }
            flag = true;
          }
        }
      }
    }
    return flag ? Status.UNDER_WATER : null;
  }

  private boolean enteringWater(SimulationEnvironment environment) {
    return environment.previousBoatStatus() == Status.IN_AIR && environment.boatStatus() == Status.IN_WATER;
  }

  private double enterWater(User user, SimulationEnvironment environment, Motion motion) {
    // AbstractBoat.floatBoat repositions the hull before paddling and moving.
    BoundingBox hull = environment.boundingBox();
    double targetY = waterLevelAbove(user, hull, motion.motionY) - environment.height() + 0.101D;
    double offset = targetY - environment.verifiedLastPositionY();
    if (user.protocolVersion() >= VER_1_21 && Collision.present(user, environment, hull.move(0, offset, 0))) {
      return 0;
    }
    motion.motionY = 0;
    return offset;
  }

  private float waterLevelAbove(User user, BoundingBox hull, double lastMotionY) {
    int maxY = ceil(hull.maxY - lastMotionY);
    for (int y = floor(hull.maxY); y < maxY; y++) {
      float height = 0;
      for (int x = floor(hull.minX); x < ceil(hull.maxX); x++) {
        for (int z = floor(hull.minZ); z < ceil(hull.maxZ); z++) {
          Fluid fluid = VolatileBlockAccess.fluidAccess(user, x, y, z);
          if (fluid.isOfWater()) {
            height = Math.max(height, fluid.heightAt(user, x, y, z));
          }
        }
      }
      if (height < 1.0F) {
        return y + height;
      }
    }
    return maxY + 1;
  }

  private void updateMotion(User user, SimulationEnvironment environment, Motion motion) {
    double gravity = user.protocolVersion() >= VER_1_20_5 ? 0.04D : 0.04F;
    double verticalAcceleration = -gravity;
    double buoyancy = 0;
    float momentum = 0.9F;
    switch (environment.boatStatus()) {
      case IN_WATER:
        buoyancy = (environment.boatWaterLevel() - environment.verifiedLastPositionY()) / environment.height();
        break;
      case UNDER_FLOWING_WATER:
        verticalAcceleration = -0.0007;
        break;
      case UNDER_WATER:
        buoyancy = 0.01F;
        momentum = 0.45F;
        break;
      case ON_LAND:
        momentum = environment.boatGlide();
        break;
    }

    motion.motionX *= momentum;
    motion.motionY += verticalAcceleration;
    motion.motionZ *= momentum;
    if (buoyancy > 0) {
      motion.motionY = (motion.motionY + buoyancy * (gravity / 0.65D)) * 0.75D;
    }
  }

  private void controlBoat(
    User user,
    MovementConfiguration configuration,
    Motion context
  ) {
    MovementMetadata movement = user.meta().movement();
    Input paddles = movement.boatInput;
    int forwardInput = configuration.forward();
    int strafeInput = configuration.strafe();

    // The branch combines opposing keys into zero. AbstractBoat applies both thrusts.
    boolean opposingPaddles = user.meta().protocol().sendsInputs() && !movement.legacyVehicleKeyInput && forwardInput == 0
      && paddles.forwardKey() && paddles.backwardKey();
    boolean forwardInputDown = opposingPaddles || forwardInput == 1;
    boolean backInputDown = opposingPaddles || forwardInput == -1;
    boolean rightInputDown = strafeInput == -1;
    boolean leftInputDown = strafeInput == 1;

    float thrust = 0.0F;
    if (rightInputDown != leftInputDown && !forwardInputDown && !backInputDown) {
      thrust += 0.005F;
    }
    if (forwardInputDown) {
      thrust += 0.04F;
    }
    if (backInputDown) {
      thrust -= 0.005F;
    }

    float heading = movement.vehicleRotation().yaw() * (float) (Math.PI / 180.0);
    boolean doubleIndex = user.protocolVersion() >= VER_1_21_11;
    boolean rounded = user.protocolVersion() >= VER_26_4;
    float sine = doubleIndex ? SinusCache.modernSin(-heading, rounded) : SinusCache.sin(-heading, false);
    float cosine = doubleIndex ? SinusCache.modernCos(heading, rounded) : SinusCache.cos(heading, false);
    context.motionX += sine * thrust;
    context.motionZ += cosine * thrust;
  }

  private float boatGlide(User user, BoundingBox hull) {
    // AbstractBoat samples contact just under the hull before moving this tick.
    BoundingBox support = new BoundingBox(hull.minX, hull.minY - 0.001D, hull.minZ, hull.maxX, hull.minY, hull.maxZ);
    int minX = floor(support.minX) - 1;
    int maxX = ceil(support.maxX) + 1;
    int minY = floor(support.minY) - 1;
    int maxY = ceil(support.maxY) + 1;
    int minZ = floor(support.minZ) - 1;
    int maxZ = ceil(support.maxZ) + 1;
    float slipperiness = 0.0F;
    int collisions = 0;

    for (int x = minX; x < maxX; ++x) {
      for (int z = minZ; z < maxZ; ++z) {
        boolean edgeX = x == minX || x == maxX - 1;
        boolean edgeZ = z == minZ || z == maxZ - 1;
        if (edgeX && edgeZ) {
          continue;
        }
        for (int y = minY; y < maxY; ++y) {
          if ((edgeX || edgeZ) && (y == minY || y == maxY - 1)) {
            continue;
          }
          if (!VolatileBlockAccess.collisionShapeAccess(user, x, y, z).intersectsWith(support)) {
            continue;
          }
          Material material = VolatileBlockAccess.typeAccess(user, x, y, z);
          if (user.protocolVersion() >= VER_1_13 && (material.name().equals("LILY_PAD") || material.name().equals("WATER_LILY"))) {
            continue;
          }
          slipperiness += BlockProperties.of(material).slipperiness();
          ++collisions;
        }
      }
    }

    return slipperiness / (float) collisions;
  }

  public enum Status {
    IN_WATER,
    UNDER_WATER,
    UNDER_FLOWING_WATER,
    ON_LAND,
    IN_AIR
  }

  @Override
  public Motion simulateAfterTick(
    User user, SimulationEnvironment environment,
    MovementConfiguration configuration,
    Position position, Motion motion
  ) {
    BoundingBox boundingBox = BoundingBox.fromPosition(user, environment, position);
    environment.setBoundingBox(boundingBox);
    Motion next = motion.copy();
    SimulationResult result = environment.simulationResult();
    if (result == null || result.actualMotion() == null) {
      return next;
    }
    if (skipsPositionUpdate(user, result)) {
      // The stationary packet hides the velocity on axes the collision left free.
      Motion velocity = result.actualMotion();
      next.setTo(
        result.resetMotionX() ? 0 : velocity.motionX,
        result.collidedVertically() ? 0 : velocity.motionY,
        result.resetMotionZ() ? 0 : velocity.motionZ
      );
    }
    if (enteringWater(environment)) {
      next.motionY = result.actualMotion().motionY;
    }
    return next;
  }

  @Override
  public float stepHeight(User user) {
    return 0.0f;
  }
}

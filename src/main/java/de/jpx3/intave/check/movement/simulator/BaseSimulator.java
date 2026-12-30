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

import de.jpx3.intave.block.BlockProperties;
import de.jpx3.intave.block.inside.BlockInsideCheck;
import de.jpx3.intave.block.inside.BlockInsideChecks;
import de.jpx3.intave.block.inside.EntityMovement;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.config.MovementConfiguration;
import de.jpx3.intave.check.movement.environment.MovementCharacteristics;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.check.movement.environment.RiptideSpin;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.diagnostic.timings.Timings;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.entity.ItemSteeredEntity;
import de.jpx3.intave.module.tracker.entity.StriderEntity;
import de.jpx3.intave.player.collider.Colliders;
import de.jpx3.intave.player.collider.complex.SimulationResult;
import de.jpx3.intave.player.effect.Effect;
import de.jpx3.intave.player.effect.Effects;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MetadataBundle;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import de.jpx3.intave.version.ProtocolVersions;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

import static de.jpx3.intave.check.movement.environment.MoveMetric.IN_LAVA;
import static de.jpx3.intave.share.ClientMath.floor;

class BaseSimulator extends Simulator {
  @Override
  public Motion simulatePreTick(
    User user, Motion baseMotion,
    SimulationEnvironment environment
  ) {
    baseMotion = baseMotion.copy();
    RiptideSpin spin = environment.riptideSpin();
    if (spin != null) {
      if (spin.expired(environment.currentTick())) {
        environment.setRiptideSpin(null);
      } else if (spin.pending()) {
        launchRiptide(user, environment, spin, baseMotion);
      }
    }
    updateAquatics(user, baseMotion, environment, false);
    environment.updateSwimming(environment.lastSprinting());
    moveOutOfBlocks(user, baseMotion, environment);
    handleSneakInWater(user, baseMotion, environment);
    simulateMotionClamp(user, baseMotion, environment);
    return baseMotion;
  }

  private void launchRiptide(User user, SimulationEnvironment environment, RiptideSpin spin, Motion velocity) {
    // TridentItem.releaseUsing always pushes, then calls Entity.move only on the ground.
    spin.push(environment, velocity);
    if (!environment.onGroundWithRiptide()) {
      environment.setRiptideSpin(spin.afterLaunch(0.0D));
      return;
    }
    SimulationResult lift = Colliders.collision(user, environment, new Motion(0, RiptideSpin.GROUND_LIFT, 0),
      environment.inWeb(), environment.verifiedLastPositionX(), environment.verifiedLastPositionY(),
      environment.verifiedLastPositionZ());
    double dy = lift.offsetMotion().motionY;
    environment.setRiptideSpin(spin.afterLaunch(dy));
    environment.setBoundingBox(environment.boundingBox().offset(0, dy, 0));
    environment.setOnGround(false);
    environment.setLastOnGround(false);
    environment.checkSupportingBlock(false, lift.offsetMotion());
    if (environment.motionMultiplier() != null || environment.inWeb()) {
      velocity.setNull();
      environment.resetMotionMultiplier();
      environment.resetInWeb();
      return;
    }

    // Sample the blocks at the end of the first move without changing the packet destination.
    SimulationEnvironment lifted = environment.mutableView();
    lifted.setPosition(environment.verifiedLastPositionX(), environment.travelStartY(), environment.verifiedLastPositionZ());
    lifted.compileSpecialBlocks();
    if (lift.collidedVertically()) {
      if (user.meta().protocol().supportsMovementAttributes()) {
        restituteMovementAfterCollisions(user, lifted, lift.withActualMotion(velocity.copy()), velocity,
          environment.gravity(), (float) user.meta().abilities().airDragModifier(), false);
      } else {
        BlockPosition position = lifted.blockBelowPosition(0.2F);
        BlockState state = user.blocks().stateAt(position);
        Motion landed = state.block().landed(state, position, lifted, velocity);
        if (landed == null) {
          velocity.motionY = 0.0D;
        } else {
          velocity.setTo(landed);
        }
      }
    }
    float speedFactor = lifted.blockSpeedFactor();
    velocity.motionX *= speedFactor;
    velocity.motionZ *= speedFactor;
  }

  private void moveOutOfBlocks(User user, Motion motion, SimulationEnvironment environment) {
    if (user.protocolVersion() >= ProtocolVersions.VER_26_3 && environment.isInVehicle()) {
      return;
    }
    BoundingBox boundingBox = environment.boundingBox();
    Position position = environment.lastPosition();
    double scaledWidth = boundingBox.width() * 0.35d;
    double positionY = boundingBox.minY + 0.5;
    Position positionA = Position.of(position.getX() - scaledWidth, positionY, position.getZ() + scaledWidth);
    Position positionB = Position.of(position.getX() - scaledWidth, positionY, position.getZ() - scaledWidth);
    Position positionC = Position.of(position.getX() + scaledWidth, positionY, position.getZ() - scaledWidth);
    Position positionD = Position.of(position.getX() + scaledWidth, positionY, position.getZ() + scaledWidth);
    pushOutOfBlocks(user, motion, environment, positionA);
    pushOutOfBlocks(user, motion, environment, positionB);
    pushOutOfBlocks(user, motion, environment, positionC);
    pushOutOfBlocks(user, motion, environment, positionD);
  }

  private void pushOutOfBlocks(User user, Motion motion, SimulationEnvironment environment, Position position) {
    BlockPosition blockPosition = position.toBlockPosition();
    if (suffocates(user, environment, blockPosition)) {
      double d0 = position.getX() - blockPosition.getX();
      double d1 = position.getZ() - blockPosition.getZ();
      Direction direction = null;
      double minPush = 9999.0;
      if (!suffocates(user, environment, blockPosition.west()) && d0 < minPush) {
        minPush = d0;
        direction = Direction.WEST;
      }
      if (!suffocates(user, environment, blockPosition.east()) && 1.0 - d0 < minPush) {
        minPush = 1.0 - d0;
        direction = Direction.EAST;
      }
      if (!suffocates(user, environment, blockPosition.north()) && d1 < minPush) {
        minPush = d1;
        direction = Direction.NORTH;
      }
      if (!suffocates(user, environment, blockPosition.south()) && 1.0 - d1 < minPush) {
	      minPush = 1.0 - d1;
	      direction = Direction.SOUTH;
      }
      if (direction != null) {
        switch (direction) {
          case WEST:
            motion.motionX = -0.1;
            break;
          case EAST:
            motion.motionX = 0.1;
            break;
          case NORTH:
            motion.motionZ = -0.1;
            break;
          case SOUTH:
            motion.motionZ = 0.1;
            break;
        }
      }
    }
  }

  private boolean suffocates(User user, SimulationEnvironment environment, BlockPosition position) {
    BoundingBox boundingBox = environment.boundingBox();
    MutableBlockPosition mutable = position.mutable();
    for (int y = (int) Math.floor(boundingBox.minY); y < Math.ceil(boundingBox.maxY); y++) {
      mutable.setY(y);
      if (environment.pistonTick().replaces(position.getX(), y, position.getZ())) continue;
      Material type = user.blocks().typeAt(mutable);
      BlockShape collisionShape = user.blocks().collisionShapeAt(mutable);
      if (type.properties(user.protocolVersion()).suffocates() && collisionShape.isCubic()) {
        return true;
      }
    }
    return false;
  }

  private void handleSneakInWater(User user, Motion motion, SimulationEnvironment environment) {
    ProtocolMetadata protocol = user.meta().protocol();
    boolean affectedByFluids = protocol.protocolVersion() < ProtocolVersions.VER_1_16_4
      || !environment.flying();
    boolean sneakingAndInWater = environment.isSneaking() && environment.inWater();
    if (protocol.aquaticUpdate() && affectedByFluids && sneakingAndInWater) {
      motion.motionY -= 0.04F;
    }
  }

  protected final void updateAquatics(
    User user, Motion baseMotion,
    SimulationEnvironment environment,
    boolean afterMove
  ) {
    boolean combined = user.meta().protocol().usesCombinedFluidInteraction();
    Motion fluidMotion = combined ? Motion.newEmpty() : baseMotion;
    updateInWater(user, fluidMotion, environment);
    updateInLava(user, fluidMotion, environment, afterMove);
    if (combined) {
      double x = baseMotion.motionX + fluidMotion.motionX;
      double z = baseMotion.motionZ + fluidMotion.motionZ;
      double magnitude = fluidMotion.length();
      if (x * x + z * z < 9.0E-6D && magnitude > 1.0E-5F && magnitude < 0.0045000000000000005D) {
        fluidMotion.normalize().multiply(0.0045000000000000005D);
      }
      baseMotion.add(fluidMotion);
    }
    if (!afterMove) {
      environment.updateEyesInWater();
    } else if (user.meta().protocol().refreshesFluidStateAfterMove()) {
      environment.updateEyesInWaterAfterMove();
    }
  }

  private void updateInWater(User user, Motion baseMotion, SimulationEnvironment environment) {
    MetadataBundle meta = user.meta();
    ProtocolMetadata clientData = meta.protocol();
    BoundingBox boundingBox = environment.boundingBox();
    if (!clientData.aquaticUpdate()) {
      boundingBox = boundingBox.grow(0.0D, -0.4000000059604645D, 0.0D);
      boundingBox = boundingBox.shrink(0.001D);
    }
    environment.setInWater(user.fluidflow().updateWaterState(
      user, environment, baseMotion, boundingBox, isPushedByFluids(environment)
    ));
  }

  private void updateInLava(
    User user, Motion baseMotion,
    SimulationEnvironment environment,
    boolean afterMove
  ) {
    ProtocolMetadata protocol = user.meta().protocol();
    if (protocol.fluidHeightBasedLavaMovement()
      && (!afterMove || protocol.refreshesFluidStateAfterMove())) {
      environment.aquaticUpdateLavaReset();
      user.fluidflow().updateLavaState(
        user, environment, baseMotion, environment.boundingBox(),
        isPushedByFluids(environment)
      );
    }
    if (environment.inLava()) {
      environment.activeTick(IN_LAVA);
    }
  }

  protected void simulateMotionClamp(
    User user, Motion baseMotion,
    SimulationEnvironment environment
  ) {
    double resetMotion = environment.resetMotion();

    if (user.meta().protocol().newMotionClampLogic()) {
      if (baseMotion.horizontalLengthSqr() < 0.000009) {
        baseMotion.motionX = 0;
        baseMotion.motionZ = 0;
      }
    } else {
      if (Math.abs(baseMotion.motionX) < resetMotion) {
        baseMotion.motionX = 0.0;
//        user.sendMessage("Motion X "+(baseMotion.motionX)+" clamped to 0.0 due to reset motion threshold: " + resetMotion);
      }
      if (Math.abs(baseMotion.motionZ) < resetMotion) {
        baseMotion.motionZ = 0.0;
//        user.sendMessage("Motion Z "+(baseMotion.motionZ)+" clamped to 0.0 due to reset motion threshold: " + resetMotion);
      }
    }

    if (Math.abs(baseMotion.motionY) < resetMotion) {
      baseMotion.motionY = 0.0;
    }
  }

  protected final void simulateJump(
    User user,
    Motion motion,
    SimulationEnvironment environment,
    MovementConfiguration configuration
  ) {
    if (!configuration.isJumping()) {
      return;
    }

    ProtocolMetadata protocol = user.meta().protocol();
    boolean inWater = environment.inWater();
    if (protocol.usesCombinedFluidInteraction()) {
      double threshold = environment.lastOnGround() && environment.eyeHeight() >= 0.4D ? 0.4D : 0.0D;
      if (environment.lavaDepth() > threshold
        || (inWater && user.fluidflow().fluidDepthAt(user, environment.boundingBox()) > threshold)) {
        motion.motionY += 0.04F;
      } else if (environment.lastOnGround()) {
        simulateGroundJump(user, motion, environment, configuration);
      }
      return;
    }
    boolean allowJumpInLiquid = false;
    if (
      protocol.aquaticUpdate() && inWater &&
      environment.onGround() && environment.pose().height(user, environment) >= 0.4
    ) {
      Position lastPosition = environment.lastPosition();
      double fluidDepth = user.fluidflow().fluidDepthAt(
        user, BoundingBox.fromPosition(user, environment, lastPosition)
      );
      allowJumpInLiquid = fluidDepth <= 0.4;
    }
    boolean allowGroundJumpInLava = false;
    if (
      protocol.fluidHeightBasedLavaMovement()
        && environment.inLava()
        && environment.lastOnGround()
    ) {
      double fluidJumpThreshold = environment.eyeHeight() < 0.4D ? 0.0D : 0.4D;
      allowGroundJumpInLava = !(environment.lavaDepth() > fluidJumpThreshold);
    }
    if (inWater && !allowJumpInLiquid) {
      motion.motionY += 0.04F;
    } else if (environment.inLava() && !allowGroundJumpInLava) {
      // #handleJumpLava
      motion.motionY += 0.04F;
    } else if (environment.lastOnGround()) {
      simulateGroundJump(user, motion, environment, configuration);
    }
  }

  private void simulateGroundJump(
    User user,
    Motion motion,
    SimulationEnvironment environment,
    MovementConfiguration configuration
  ) {
    motion.motionY = user.protocolVersion() >= ProtocolVersions.VER_1_21_2
      ? Math.max(environment.jumpMotion(), environment.baseMotionY())
      : environment.jumpMotion();
    if (configuration.isSprinting()) {
      motion.motionX -= environment.yawSine() * 0.2F;
      motion.motionZ += environment.yawCosine() * 0.2F;
    }
  }

  private void simulateFlyingInput(
    User user,
    Motion motion,
    SimulationEnvironment environment,
    MovementConfiguration configuration
  ) {
    MetadataBundle meta = user.meta();
    ProtocolMetadata protocol = meta.protocol();
    boolean jumping = configuration.isJumping();
    if (jumping
      && meta.abilities().startedFlying()
      && protocol.protocolVersion() >= ProtocolVersions.VER_1_20_5
      && environment.lastOnGround()) {
      simulateGroundJump(user, motion, environment, configuration);
    }

    float flyingStep = meta.abilities().flySpeed() * 3.0F;
    if (protocol.protocolVersion() >= ProtocolVersions.VER_1_14) {
      int verticalInput = (jumping ? 1 : 0) - (environment.isSneaking() ? 1 : 0);
      if (verticalInput != 0) {
        motion.motionY += (double) (verticalInput * flyingStep);
      }
      return;
    }
    double legacyStep = protocol.isPreMinecraft8() ? 0.15D : flyingStep;
    if (environment.isSneaking()) {
      motion.motionY -= legacyStep;
    }
    if (jumping) {
      motion.motionY += legacyStep;
    }
  }

  @Override
  public Simulation simulateTick(
    User user, Motion motion,
    SimulationEnvironment environment,
    MovementConfiguration configuration
  ) {
    Timings.CHECK_PHYSICS_SIMULATOR.start();
    Timings.CHECK_PHYSICS_SIMULATOR_BASE.start();
    // guessed movement configuration
    float forward = configuration.forward() * 0.98f;
    float strafe = configuration.strafe() * 0.98f;
    boolean handActive = configuration.isHandActive();
    boolean jumped = configuration.isJumping();
    boolean sprinting = configuration.isSprinting();

    // static movement configuration
    MetadataBundle meta = user.meta();
    ProtocolMetadata protocol = meta.protocol();
    Pose pose = environment.pose();

    float yawSine = environment.yawSine();
    float yawCosine = environment.yawCosine();
    double positionX = environment.verifiedLastPositionX();
    double positionY = environment.travelStartY();
    double positionZ = environment.verifiedLastPositionZ();
    boolean inWater = environment.inWater();
    boolean inLava = environment.inLava();
    boolean swimming = environment.isSwimming();
    boolean affectedByFluids = isAffectedByFluids(environment);
    boolean flying = environment.flying() && !environment.isInVehicle();
    boolean undoFlightSneakSlowdown = flying
      && protocol.protocolVersion() >= ProtocolVersions.VER_1_9
      && protocol.protocolVersion() < ProtocolVersions.VER_1_15
      && environment.isSneaking();
    boolean crouching;
    if (protocol.beeUpdate()) {
      crouching = !environment.flying()
        && !swimming
        && !environment.isInVehicle()
        && environment.isPoseClear(Pose.CROUCHING)
        && (environment.lastSneaking()
          || !environment.shouldBeInSleepingPose()
          && !environment.isPoseClear(Pose.STANDING));
    } else if (protocol.alternativeSneak()) {
      crouching = pose == Pose.CROUCHING || environment.isSneaking();
    } else {
      crouching = environment.isSneaking();
    }
    crouching = environment.resolveCrouchingInputSlowdown(crouching);
    boolean visuallyCrawling = protocol.applyModernCollider()
      && !flying
      && !inWater
      && (pose == Pose.SWIMMING
        || (!environment.shouldHaveFallFlyingPose() && pose == Pose.FALL_FLYING));
    boolean waterUpdate = protocol.aquaticUpdate();

    motion = motion.copy();

    if (crouching || visuallyCrawling) {
      float sneakingSpeed = user.meta().abilities().sneakingSpeed(user.meta().inventory().playerInventory());
      forward *= sneakingSpeed;
      strafe *= sneakingSpeed;
    }
    if (handActive) {
      float itemUseSpeedMultiplier = environment.itemUseSpeedMultiplier();
      forward *= itemUseSpeedMultiplier;
      strafe *= itemUseSpeedMultiplier;
    }
    if (undoFlightSneakSlowdown) {
      // 1.9-1.14 first apply the ordinary 0.3 sneak slowdown in the input
      // handler, then divide it back out here while flying.
      forward = (float) ((double) forward / 0.3D);
      strafe = (float) ((double) strafe / 0.3D);
    }

    if (flying) {
      simulateFlyingInput(user, motion, environment, configuration);
    } else {
      simulateJump(user, motion, environment, configuration);
    }
    if (waterUpdate && swimming) {
      double d3 = environment.lookVector().y();
      double d4 = d3 < -0.2D ? 0.085D : 0.06D;
      // please verify if this is not actually the last position
      boolean liquidPresent = !user.blocks().fluidAt(positionX, positionY + 1.0 - 0.1, positionZ).isDry();
      if (d3 <= 0.0D || jumped || liquidPresent) {
        motion.motionY += (d3 - motion.motionY) * d4;
      }
    }
    if (inWater && affectedByFluids) {
      performSimulationInWaterOfState(user, motion, environment, sprinting, forward, strafe, yawSine, yawCosine);
    } else if (inLava && affectedByFluids) {
      performLavaSimulationOfState(motion, forward, strafe, yawSine, yawCosine);
    } else {
      performDefaultMoveSimulationOfState(
        user, motion, environment,
        forward, strafe, yawSine, yawCosine,
        sprinting, flying
      );
    }

    Timings.CHECK_PHYSICS_SIMULATOR_BASE_COLLIDER.start();
    SimulationResult collisionResult = Colliders.collision(user, environment, motion, environment.inWeb(), positionX, positionY, positionZ);
    RiptideSpin spin = environment.riptideSpin();
    if (spin != null && spin.launching(environment.currentTick())) {
      collisionResult = collisionResult.withVerticalOffset(spin.lift(environment.currentTick()));
    }
    Timings.CHECK_PHYSICS_SIMULATOR_BASE_COLLIDER.stop();
    Timings.CHECK_PHYSICS_SIMULATOR_BASE.stop();
    Timings.CHECK_PHYSICS_SIMULATOR.stop();
    return Simulation.of(user, configuration, environment, collisionResult);
  }

  private void performSimulationInWaterOfState(
    User user, Motion context,
    SimulationEnvironment environment,
    boolean sprinting,
    float moveForward, float moveStrafe,
    float yawSine, float yawCosine
  ) {
    float friction = interpolatedWaterFriction(
      user, environment, 0.02F, environment.aiMoveSpeed(sprinting)
    );
    performRelativeMoveSimulationOfState(
      context, friction, yawSine, yawCosine, moveForward, moveStrafe);
  }

  private void performLavaSimulationOfState(
    Motion context,
    float moveForward,
    float moveStrafe,
    float yawSine,
    float yawCosine
  ) {
    float friction = 0.02f;
    performRelativeMoveSimulationOfState(context, friction, yawSine, yawCosine, moveForward, moveStrafe);
  }

  private void performDefaultMoveSimulationOfState(
    User user,
    Motion context,
    SimulationEnvironment environment,
    float moveForward, float moveStrafe,
    float yawSine, float yawCosine,
    boolean sprinting,
    boolean flying
  ) {
    float acceleration = environment.friction(sprinting);
    if (flying && !environment.lastOnGround()) {
      // ViaRewind already includes the sprint boost in the 1.7.10 abilities packet.
      boolean applySprintBoost = sprinting && !user.meta().protocol().isPreMinecraft8();
      acceleration = user.meta().abilities().flySpeed() * (applySprintBoost ? 2.0F : 1.0F);
    }
    performRelativeMoveSimulationOfState(
      context, acceleration, yawSine, yawCosine, moveForward, moveStrafe
    );

    boolean onClimbable = MovementCharacteristics.onClimbable(
      user,
      environment.verifiedLastPositionX(),
      environment.travelStartY(),
      environment.verifiedLastPositionZ()
    );
    if (flying && user.protocolVersion() >= ProtocolVersions.VER_1_21_5) {
      onClimbable = false;
    }

    if (onClimbable) {
      float axisLimit = 0.15F;
      context.motionX = ClientMath.clamp_double(context.motionX, -axisLimit, axisLimit);
      context.motionZ = ClientMath.clamp_double(context.motionZ, -axisLimit, axisLimit);
      if (context.motionY < -axisLimit) {
        context.motionY = -axisLimit;
      }

      Material type = user.blocks().typeAt(
        floor(environment.verifiedLastPositionX()),
        floor(environment.travelStartY()),
        floor(environment.verifiedLastPositionZ())
      );
      if (environment.isSneaking() && context.motionY < 0.0D && type.properties(user.protocolVersion()).climbableSneakLimit()) {
        context.motionY = 0.0D;
      }
    }
  }

  // moveRelative
  private void performRelativeMoveSimulationOfState(
    Motion motion,
    float friction,
    float yawSine,
    float yawCosine,
    float moveForward,
    float moveStrafe
  ) {
    float f = moveStrafe * moveStrafe + moveForward * moveForward;
    if (f >= 0.0001f) {
      f = (float) Math.sqrt(f);
      f = friction / Math.max(1.0f, f);
      moveStrafe *= f;
      moveForward *= f;
      motion.motionX += moveStrafe * yawCosine - moveForward * yawSine;
      motion.motionZ += moveForward * yawCosine + moveStrafe * yawSine;
    }
  }

  @Override
  public Motion simulateAfterTick(
    User user,
    SimulationEnvironment environment,
    MovementConfiguration configuration,
    Position position, Motion motion
  ) {
    SimulationResult result = environment.simulationResult();
    RiptideSpin spin = environment.riptideSpin();
    // Neither the separate lift nor the clipped travel distance is a velocity.
    Motion actualMoveMotion = result == null ? null : result.actualMotion();
    boolean launching = spin != null && spin.launching(environment.currentTick());
    motion = launching && actualMoveMotion != null ? actualMoveMotion.copy() : motion.copy();
    boolean affectedByFluids = isAffectedByFluids(environment);
    boolean flying = environment.flying() && !environment.isInVehicle();
    double flyingInputMotionY = motion.motionY;
    double motionYBeforeMove = actualMoveMotion == null ? motion.motionY : actualMoveMotion.motionY;
    boolean fallingBeforeMove = motionYBeforeMove <= 0.0D;
//    SimulationResult beforeMoveCollider = environment.result();
//    Motion actualMotion = beforeMoveCollider == null ? null : beforeMoveCollider.actualMotion();
//    if (actualMotion != null) {
//      motion.motionX = actualMotion.motionX();
//      motion.motionZ = actualMotion.motionZ();
//    }
    Player player = user.player();
    MetadataBundle meta = user.meta();
    ProtocolMetadata protocol = meta.protocol();

    boolean storedVelocityCleared = environment.motionMultiplier() != null || environment.inWeb();
    if (environment.motionMultiplier() != null) {
      motion.setNull();
      environment.resetMotionMultiplier();
    }

    boolean elytraFlying = environment.mount() == null && environment.shouldHaveFallFlyingPose();
    boolean inWater = environment.inWater();
    boolean inLava = environment.inLava() && !(environment.mount() instanceof StriderEntity);
    double lavaDepthBeforeMove = environment.lavaDepth();
	  double gravity = environment.gravity();
    double slipperiness;
    boolean movementAttributes = protocol.supportsMovementAttributes();
    float airDragModifier = movementAttributes ? (float) environment.body().airDragModifier() : 1.0F;
    float airDrag = movementAttributes ? MovementCharacteristics.computeModifiedFriction(0.91F, airDragModifier) : 0.91F;

    if (environment.lastOnGround()) {
      double blockPositionX = floor(environment.verifiedLastPositionX());
      double blockPositionY = floor(environment.verifiedLastPositionY() - environment.frictionPosSubtraction());
      double blockPositionZ = floor(environment.verifiedLastPositionZ());
      float blockFriction = MovementCharacteristics.currentBlockFriction(
        user, environment, blockPositionX, blockPositionY, blockPositionZ
      );
      if (movementAttributes) {
        blockFriction = MovementCharacteristics.computeModifiedFriction(
          blockFriction,
          (float) environment.body().frictionModifier()
        );
      }
      slipperiness = blockFriction * airDrag;
    } else {
      slipperiness = airDrag;
    }

    BoundingBox boundingBox = BoundingBox.fromPosition(user, environment, position);
    environment.setBoundingBox(boundingBox);

    if (environment.inWeb()) {
      motion.setNull();
      environment.resetInWeb();
    }

    if (result != null && result.offsetMotionDiffersFromActualMotionInXZ()) {
      Motion actualMotion = result.actualMotion();
      if (actualMotion != null && configuration.overrideEndMotionToActualMotion()) {
        motion.setTo(actualMotion);
      }
    }

    // Entity.move updates support from the collision, even when a web cleared stored velocity.
    if (user.meta().protocol().trailsAndTailsUpdate() && result != null) {
      environment.checkSupportingBlock(result.onGround(), result.travelOffset());
      environment.compileSpecialBlocks();
    }

    if (!protocol.usesCombinedFluidInteraction()) {
      updateFallStateAfter(user, environment, motion, environment.onGround());
    }

    if (movementAttributes) {
      restituteMovementAfterCollisions(user, environment, result, motion, gravity, airDragModifier, storedVelocityCleared);
    } else {
      if (environment.motionXReset()) {
        motion.setMotionX(0.0);
      }
      if (environment.motionZReset()) {
        motion.setMotionZ(0.0);
      }
    }

    simulateMovementOfCollidedBlocksAfter(user, environment, configuration, motion);

    if (environment.mount() == null || !environment.mount().applyTravelDrag(motion, inWater, inLava)) {
      if (inWater && affectedByFluids) {
        simulateWaterAfter(user, environment, configuration, motion, gravity);
      } else if (inLava && affectedByFluids) {
        simulateLavaAfter(
          user, environment, configuration, motion, gravity,
          fallingBeforeMove, lavaDepthBeforeMove
        );
      } else if (!elytraFlying) {
        simulateNormalAfter(
          user, environment, configuration, motion, gravity,
          slipperiness, movementAttributes, airDragModifier
        );
      }
    }

    if (user.meta().protocol().newBlockEntityIntersectionLogic()) {
      if (!protocol.usesCombinedFluidInteraction()) environment.aquaticUpdateLavaReset();
      applyEffectsFromBlocks(user, environment, configuration, motion);
    }

    if (flying) {
      motion.motionY = flyingInputMotionY * 0.6D;
      int protocolVersion = protocol.protocolVersion();
      if (protocolVersion >= ProtocolVersions.VER_1_9
        && protocolVersion < ProtocolVersions.VER_1_21_2) {
        environment.resetFallDistance();
      }
    }

    if (protocol.combatUpdate()) {
      if (spin != null) {
        spin.checkContact(environment, boundingBox, motion);
      }
      if (environment.mount() == null) {
        performGlobalEntityPush(user, environment, motion, boundingBox);
      } else {
        environment.setPushedByEntity(false);
      }
    }

    if (protocol.fireworkBoostTicksAfterPlayer() && environment.mount() == null
      && environment.shouldHaveFallFlyingPose()) {
      applyAttachedFireworkBoosts(
        motion,
        environment.lookVector(),
        environment.activeFireworkRockets()
      );
    }

    return motion;
  }

  private static boolean isPushedByFluids(SimulationEnvironment environment) {
    return environment.mount() == null ? isAffectedByFluids(environment) : environment.mount().isPushedByFluids();
  }

  private static boolean isAffectedByFluids(SimulationEnvironment environment) {
    // Player.isAffectedByFluids: active ability flight still updates fluid occupancy,
    // but fluid flow and LivingEntity's water/lava travel paths are bypassed.
    return environment.mount() != null || !environment.flying();
  }

  private void applyAttachedFireworkBoosts(
    Motion motion, RawVector3d lookVector, int rocketCount
  ) {
    for (int rocket = 0; rocket < rocketCount; rocket++) {
      motion.motionX += lookVector.x() * 0.1D
        + (lookVector.x() * 1.5D - motion.motionX) * 0.5D;
      motion.motionY += lookVector.y() * 0.1D
        + (lookVector.y() * 1.5D - motion.motionY) * 0.5D;
      motion.motionZ += lookVector.z() * 0.1D
        + (lookVector.z() * 1.5D - motion.motionZ) * 0.5D;
    }
  }

  private void updateFallStateAfter(
    User user, SimulationEnvironment environment,
    Motion motion, boolean onGround
  ) {
    if (!environment.inWater()) {
      updateAquatics(user, motion, environment, true);
    }
    if (onGround) {
      environment.resetFallDistance();
    } else if (motion.motionY() < 0.0D) {
      environment.addFallDistance(-motion.motionY());
    }
  }

  private void simulateMovementOfCollidedBlocksAfter(
    User user, SimulationEnvironment environment,
    MovementConfiguration configuration, Motion motion
  ) {
    MetadataBundle meta = user.meta();
    ProtocolMetadata clientData = meta.protocol();

    BlockPosition position = environment.blockBelowPosition(0.2F);
    BlockState state = user.blocks().stateAt(position);
    state.block().fallenUpon(state, position, environment);

    // onLanded
    if (!clientData.supportsMovementAttributes()
      && environment.collidedVertically()) {
      Motion collisionVector = state.block().landed(
        state, position, environment, new Motion(motion.motionX, environment.baseMotionY(), motion.motionZ)
      );
      if (collisionVector != null) {
        motion.setTo(collisionVector);
      } else {
        motion.motionY = 0.0;
      }
    }

    // Block collisions

    if (!clientData.newBlockEntityIntersectionLogic()) {
      environment.aquaticUpdateLavaReset();
      applyEffectsFromBlocks(user, environment, configuration, motion);
    }

    if (clientData.beeUpdate()
      && !environment.flying()
      && !environment.shouldHaveFallFlyingPose()) {
      if (clientData.supportsMovementEfficiencyAttribute() || clientData.protocolVersion() < ProtocolVersions.VER_1_16
        || !environment.blockOnPositionSoulSpeedAffected() || environment.mount() != null || meta.inventory().playerInventory().soulSpeedLevel() <= 0) {
        float speedFactor = environment.blockSpeedFactor();
        motion.motionX *= speedFactor;
        motion.motionZ *= speedFactor;
      }
    }
  }

  private void restituteMovementAfterCollisions(
    User user,
    SimulationEnvironment environment,
    SimulationResult result,
    Motion motion,
    double gravity,
    float airDragModifier,
    boolean storedVelocityCleared
  ) {
    if (result == null) {
      return;
    }

    Motion collisionInput = result.intermittentResult() == null
      ? result.actualMotion()
      : result.intermittentResult();

    if (collisionInput == null || result.offsetMotion() == null) {
      return;
    }

    Motion clippedMovement = result.travelOffset();
    boolean xCollision = !similar(collisionInput.motionX, clippedMovement.motionX);
    boolean zCollision = !similar(collisionInput.motionZ, clippedMovement.motionZ);
    boolean horizontalCollision = xCollision || zCollision;
    boolean movedVertically = Math.abs(collisionInput.motionY) > 0.0D;
    if (!(movedVertically && result.collidedVertically()) && !horizontalCollision) {
      return;
    }

    boolean suppressingBounce = environment.mount() == null && environment.isSneaking();
    double restitution = suppressingBounce ? 0.0D : environment.body().bounciness();
    // Entity.move collides the displacement (after stuck-speed/edge transforms),
    // but restitution reads getDeltaMovement(), which a stuck-speed multiplier clears.
    Motion currentMovement = storedVelocityCleared ? Motion.newEmpty() : result.actualMotion();
    if (currentMovement == null) {
      return;
    }
    double currentMotionX = currentMovement.motionX;
    double currentMotionY = currentMovement.motionY;
    double currentMotionZ = currentMovement.motionZ;
    if (xCollision) {
      motion.motionX = -currentMotionX * restitution;
    }
    if (zCollision) {
      motion.motionZ = -currentMotionZ * restitution;
    }

    if (result.collidedVertically()) {
      if (result.onGround()) {
        BlockProperties effectBlock = environment.collideMaterial().properties(user.protocolVersion());
        boolean belowBounceThreshold = user.protocolVersion() >= ProtocolVersions.VER_26_3
          ? -currentMotionY <= gravity : -currentMotionY < gravity;
        restitution = !belowBounceThreshold
          && !suppressingBounce
          && !effectBlock.suppressesBounce()
          ? Math.max(restitution, effectBlock.bounceRestitution())
          : 0.0D;
      }

      double gravityCompensation;
      double effectiveDrag;
      if (restitution > 0.0D) {
        double portionWithMovement = clippedMovement.motionY / currentMotionY;
        gravityCompensation = portionWithMovement * gravity;
        float airDrag = MovementCharacteristics.computeModifiedFriction(0.98F, airDragModifier);
        effectiveDrag = 1.0D + portionWithMovement * ((double) airDrag - 1.0D);
      } else {
        gravityCompensation = 0.0D;
        effectiveDrag = 1.0D;
      }

      motion.motionY = (gravityCompensation - currentMotionY) * effectiveDrag * restitution;
    }
  }

  private static boolean similar(double first, double second) {
    return Math.abs(second - first) < 1.0E-5F;
  }

  private void applyStepOnMechanics(
    User user, SimulationEnvironment environment,
    Motion motion
  ) {
    if (environment.onGround()) {
      BlockPosition position = environment.blockBelowPosition(0.2F);
      BlockState state = user.blocks().stateAt(position);
      Motion newMotion = state.block().stepOn(state, position, environment, motion);
      if (newMotion != null) {
        motion.setTo(newMotion);
      }
    }
  }

  private void applyEffectsFromBlocks(
    User user, SimulationEnvironment environment,
    MovementConfiguration configuration, Motion motion
  ) {
    if (environment.onGround()) {
      applyStepOnMechanics(user, environment, motion);
    }
    SimulationResult result = environment.simulationResult();
    Position from = environment.lastPosition();
    Position to = environment.position();
    Motion intermittentResult = result.intermittentResult();
    List<EntityMovement> movements;
    RiptideSpin spin = environment.riptideSpin();
    double lift = spin == null ? 0.0D : spin.lift(environment.currentTick());
    if (lift > 0.0D) {
      Position lifted = from.add(0, lift, 0);
      movements = Arrays.asList(EntityMovement.of(from, lifted, new Motion(0, RiptideSpin.GROUND_LIFT, 0)),
        EntityMovement.of(lifted, to, intermittentResult));
    } else {
      movements = Collections.singletonList(EntityMovement.of(from, to, intermittentResult));
    }
    BlockInsideCheck check = BlockInsideChecks.select(user, user.blockInsideChecks(), configuration);
    if (user.meta().protocol().usesCombinedFluidInteraction()) {
      boolean touchedWater = check.checkInsideBlocksAndWater(user, environment, motion, movements);
      if (environment.onGround() || environment.inWater() || touchedWater) {
        environment.resetFallDistance();
      } else {
        double dy = to.getY() - (from.getY() + lift);
        if (dy < 0.0D) environment.addFallDistance(-dy);
        if (environment.inLava()) environment.addFallDistance(-environment.fallDistance() * 0.5D);
      }
    } else {
      check.checkInsideBlocks(user, environment, motion, movements);
    }
  }

  private void simulateWaterAfter(
    User user,
    SimulationEnvironment environment,
    MovementConfiguration configuration,
    Motion motion,
    double gravity
  ) {
    MetadataBundle meta = user.meta();
    ProtocolMetadata protocol = meta.protocol();
	  float motionXZMultiplier;
    if (protocol.aquaticUpdate()) {
      motionXZMultiplier = environment.mount() == null
        ? (configuration.isSprinting() ? 0.9F : 0.8F) : environment.mount().waterSlowdown();
    } else {
      motionXZMultiplier = 0.8f;
    }
    motionXZMultiplier = interpolatedWaterFriction(
      user, environment, motionXZMultiplier, 0.54600006F
    );
    if (protocol.aquaticUpdate() && environment.body().potions().has(Effect.DOLPHINS_GRACE)) {
      motionXZMultiplier = 0.96F;
    }
    motion.motionX *= motionXZMultiplier;
    motion.motionY *= 0.8f;
    motion.motionZ *= motionXZMultiplier;
    if (!protocol.aquaticUpdate()) {
      motion.motionY -= 0.02D;
    }
    if (protocol.aquaticUpdate() && (environment.mount() != null || !configuration.isSprinting())) {
      if (motion.motionY <= 0.0D
        && Math.abs(motion.motionY - 0.005D) >= 0.003D
        && Math.abs(motion.motionY - gravity / 16.0D) < 0.003D
      ) {
        motion.motionY = -0.003D;
      } else {
        motion.motionY -= gravity / 16.0D;
      }
    }

    jumpOutOfFluid(user, environment, configuration, motion);
  }

  private void jumpOutOfFluid(User user, SimulationEnvironment environment, MovementConfiguration configuration, Motion motion) {
    if (!environment.collidedHorizontally()) return;
    if (user.meta().protocol().usesCombinedFluidInteraction() && environment.mount() == null
      && !configuration.isJumping() && !environment.isSwimming()) {
      return;
    }

    double offsetY = user.meta().protocol().aquaticUpdate()
      ? motion.motionY + 0.6F - environment.positionY() + environment.travelStartY()
      : motion.motionY + 0.3F;
    if (MovementCharacteristics.isOffsetPositionInLiquid(user, environment, environment.boundingBox(), motion.motionX, offsetY, motion.motionZ)) {
      motion.motionY = 0.3F;
    }
  }

  protected final float interpolatedWaterFriction(
    User user,
    SimulationEnvironment environment,
    float currentValue,
    float efficientValue
  ) {
    MetadataBundle meta = user.meta();
    if (meta.protocol().supportsWaterMovementEfficiencyAttribute()) {
      float efficiency = (float) environment.body().waterMovementEfficiency();
      if (!environment.lastOnGround()) {
        efficiency *= 0.5F;
      }
      return efficiency > 0.0F
        ? currentValue + (efficientValue - currentValue) * efficiency
        : currentValue;
    }

    if (environment.mount() != null) {
      return currentValue;
    }
    float depthStrider = meta.inventory().playerInventory().depthStriderLevel();
    if (depthStrider > 3.0F) {
      depthStrider = 3.0F;
    }
    if (!environment.lastOnGround()) {
      depthStrider *= 0.5F;
    }
    return depthStrider > 0.0F
      ? currentValue + (efficientValue - currentValue) * depthStrider / 3.0F
      : currentValue;
  }

  private void simulateLavaAfter(
    User user,
    SimulationEnvironment environment,
    MovementConfiguration configuration,
    Motion motion,
    double gravity,
    boolean fallingBeforeMove,
    double lavaDepthBeforeMove
  ) {
    ProtocolMetadata protocol = user.meta().protocol();

    if (protocol.fluidHeightBasedLavaMovement()) {
      double lavaDepth = protocol.refreshesFluidStateAfterMove()
        ? environment.lavaDepth()
        : lavaDepthBeforeMove;
      double lavaJumpThreshold = environment.eyeHeight() < 0.4D ? 0.0D : 0.4D;
      if (lavaDepth <= lavaJumpThreshold) {
        motion.motionX *= 0.5D;
        motion.motionY *= 0.8F;
        motion.motionZ *= 0.5D;

        if (gravity != 0.0D && (environment.mount() != null || !configuration.isSprinting())) {
          if (fallingBeforeMove
            && Math.abs(motion.motionY - 0.005D) >= 0.003D
            && Math.abs(motion.motionY - gravity / 16.0D) < 0.003D) {
            motion.motionY = -0.003D;
          } else {
            motion.motionY -= gravity / 16.0D;
          }
        }
      } else {
        motion.multiply(0.5D);
      }
    } else {
      motion.multiply(0.5D);
    }

    motion.motionY -= protocol.aquaticUpdate() ? gravity / 4.0D : 0.02D;

    jumpOutOfFluid(user, environment, configuration, motion);
  }

  private void simulateNormalAfter(
    User user,
    SimulationEnvironment environment,
    MovementConfiguration configuration,
    Motion motion,
    double gravity,
    double slipperiness,
    boolean movementAttributes,
    float airDragModifier
  ) {
    boolean climbable = (environment.mount() == null || environment.mount() instanceof ItemSteeredEntity)
      && MovementCharacteristics.onClimbable(user, environment.positionX(), environment.positionY(), environment.positionZ());
    if (climbable) {
      // calling isJumping will cause a recompute
      if (environment.collidedHorizontally() || configuration.isJumping()) {
//        motion.motionY = Math.max(motion.motionY, 0.2D);
        motion.motionY = 0.2;
      }
    }

    Effects potions = environment.body().potions();
    if (user.meta().protocol().combatUpdate() && potions.has(Effect.LEVITATION)) {
      int levitationLevel = potions.levitation().level();
      motion.motionY += (0.05D * (double) (levitationLevel) - motion.motionY) * 0.2D;
      environment.resetFallDistance();
    } else if (user.protocolVersion() < ProtocolVersions.VER_1_14) {
      // 1.8 truncated the coordinates for this check. From 1.14 the client level always reports a loaded chunk here.
      boolean truncate = user.protocolVersion() < ProtocolVersions.VER_1_9;
      int x = truncate ? (int) environment.positionX() : floor(environment.positionX());
      int z = truncate ? (int) environment.positionZ() : floor(environment.positionZ());
      if (user.blocks().isChunkLoaded(x >> 4, z >> 4)) {
        motion.motionY -= gravity;
      } else {
        motion.motionY = environment.positionY() > 0.0D ? -0.1D : 0.0D;
      }
    } else {
      motion.motionY -= gravity;
    }
    motion.motionX *= slipperiness;
    motion.motionY *= movementAttributes
      ? MovementCharacteristics.computeModifiedFriction(0.98F, airDragModifier)
      : 0.98F;
    motion.motionZ *= slipperiness;
  }

  private void performGlobalEntityPush(User user, SimulationEnvironment environment, Motion context, BoundingBox boundingBox) {
    Collection<Entity> entities = user.meta().connection().tracedEntities();
    environment.setPushedByEntity(false);
    if (entities.isEmpty() || user.meta().abilities().inGameMode(GameMode.SPECTATOR)) return;
    for (Entity entity : entities) {
      if (!entity.tracingEnabled() || !entity.hasTypeData() || entity.typeData().isArmorStand()) {
        continue;
      }
      BoundingBox entityBoundingBox = entity.boundingBox();
      if (!entityBoundingBox.growHorizontally(0.2).intersectsWith(boundingBox)
        || !entity.teamAllowsPush(user)) {
        continue;
      }
      environment.setPushedByEntity(true);
      if (entityBoundingBox.intersectsWith(boundingBox)) {
        applyEntityPush(environment, context, entity);
      }
    }
  }

  private void applyEntityPush(SimulationEnvironment environment, Motion motionVector, Entity entity) {
    double xDistance = environment.positionX() - entity.position.posX;
    double zDistance = environment.positionZ() - entity.position.posZ;
    double biggerDistance = ClientMath.abs_max(xDistance, zDistance);
    if (biggerDistance >= (double) 0.01F) {
      biggerDistance = ClientMath.sqrt_double(biggerDistance);
      xDistance = xDistance / biggerDistance;
      zDistance = zDistance / biggerDistance;
      double pushFactor = 1.0D / biggerDistance;
      if (pushFactor > 1.0D) {
        pushFactor = 1.0D;
      }
      xDistance = xDistance * pushFactor;
      zDistance = zDistance * pushFactor;
      xDistance *= 0.05F;
      zDistance *= 0.05F;
      if (!environment.isInVehicle()) {
        environment.setPushedByEntity(true);
        motionVector.motionX += xDistance;
        motionVector.motionZ += zDistance;
      }
    }
  }

  @Override
  public float stepHeight(User user) {
    if (user.meta().protocol().isPreMinecraft8()) return 0.5f;
    if (!user.meta().protocol().supportsStepHeightAttribute()) {
      return super.stepHeight(user);
    }
    return (float) user.meta().abilities().stepHeight();
  }
}

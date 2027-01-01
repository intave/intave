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

package de.jpx3.intave.check.movement.validation;

import de.jpx3.intave.IntaveControl;
import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.access.VolatileBlockAccess;
import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.type.BlockTypeAccess;
import de.jpx3.intave.check.CheckStatistics;
import de.jpx3.intave.check.movement.Movement;
import de.jpx3.intave.check.movement.config.MovementConfiguration;
import de.jpx3.intave.check.movement.environment.MovementCharacteristics;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.check.movement.evaluation.EvaluationTag;
import de.jpx3.intave.check.movement.evaluation.LegacyWebContact;
import de.jpx3.intave.check.movement.evaluation.NearbyBlockRefresh;
import de.jpx3.intave.check.movement.evaluation.SimulationEvaluator;
import de.jpx3.intave.check.movement.search.TickSearch;
import de.jpx3.intave.check.movement.simulator.Simulation;
import de.jpx3.intave.check.movement.simulator.Simulator;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionContext;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.mitigate.AttackNerfStrategy;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.module.violation.ViolationContext;
import de.jpx3.intave.player.FaultKicks;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserLocal;
import de.jpx3.intave.user.meta.*;
import de.jpx3.intave.user.storage.ViolationBufferStorage;
import de.jpx3.intave.version.MinecraftVersion;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import static de.jpx3.intave.check.movement.environment.MoveMetric.*;
import static de.jpx3.intave.check.movement.evaluation.DefaultSimulationEvaluator.scoreHorizontalOverspeed;
import static de.jpx3.intave.check.movement.evaluation.DefaultSimulationEvaluator.scoreVerticalDeviation;
import static de.jpx3.intave.math.MathHelper.formatDouble;
import static de.jpx3.intave.math.MathHelper.formatPosition;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_2;

/** Validates the selected simulation after its environment has been committed. */
public final class MovementValidation {
  private static final double OFFSET_THRESHOLD = 0.7;
  private static final double VELOCITY_VL_THRESHOLD = 6;
  private static final double REDUCE_INTERNAL_VL_MULTIPLIER = 50.0;
  private static final double REDUCE_OFFSET_MULTIPLIER = 8.0;

  private static final long TOTAL_RESET = 1000 * 60 * 60;
  private static final int AVAILABLE_POINTS = 8;
  private static final long BURST_WINDOW = 8000;
  private static final long BURST_CONGESTION = 2;

  private final Movement check;
  private final SimulationEvaluator evaluator;
  private final UserLocal<Validator> validators = UserLocal.withInitial(Validator::new);

  public MovementValidation(Movement check, SimulationEvaluator evaluator) {
    this.check = check;
    this.evaluator = evaluator;
  }

  public boolean validate(User user, TickSearch tickSearch) {
    Validator validator = validators.get(user);
    // A nested dispatch or a new session with the same UUID must have its own state.
    if (validator.user != user || !validator.inUse.compareAndSet(false, true)) {
      validator = new Validator(user);
    }
    try {
      return validator.validate(tickSearch);
    } finally {
      validator.release();
    }
  }

  final class Validator {
    private final AtomicBoolean inUse = new AtomicBoolean();
    final User user;
    final MovementMetadata movementData;
    final InventoryMetadata inventory;
    final ProtocolMetadata protocol;
    final ViolationMetadata violationLevelData;
    private final MovementDebug debug;

    private final Motion receivedMotion = Motion.newEmpty();
    private final Motion predictedMotion = Motion.newEmpty();
    private final Motion expectedMotion = Motion.newEmpty();
    final Position previousPosition = Position.mutableEmpty();
    final Position receivedPosition = Position.mutableEmpty();
    final Set<EvaluationTag> verticalTags = EnumSet.noneOf(EvaluationTag.class);
    final Set<EvaluationTag> horizontalTags = EnumSet.noneOf(EvaluationTag.class);

    private Player player;
    private BlockCache blockStateAccess;
    Simulation simulation;
    private Simulation webSetback;
    private Motion actualMotion;

    private boolean spectator;
    private boolean bypass;
    private boolean flying;
    private boolean flightFallDamageImmune;
    private boolean clientChunkLoaded;
    private boolean unconfirmedTeleportFloor;
    int keyForward, keyStrafe;
    private double differenceX, differenceY, differenceZ;
    double distance;
    private LegacyWebContact.Deviation web;
    private double verticalViolationIncrease;
    private double horizontalViolationIncrease;
    private double violationLevelIncrease;
    private boolean velocityDetected;
    private boolean flyingJump;

    Validator(User user) {
      this.user = user;
      MetadataBundle meta = user.meta();
      movementData = meta.movement();
      inventory = meta.inventory();
      protocol = meta.protocol();
      violationLevelData = meta.violationLevel();
      debug = new MovementDebug(this);
    }

    private boolean validate(TickSearch tickSearch) {
      prepare(tickSearch.simulation());
      boolean onLadder = updateClimbableState();
      boolean skipVLCalculation = distance <= 0.00005 || unconfirmedTeleportFloor;
      calculateViolations(onLadder, skipVLCalculation);
      web = webDeviation(onLadder);

      BoundingBox bounds = movementData.boundingBox();
      boolean uncertainMount = movementData.simulator() == Simulators.MOUNT
        && (!clientChunkLoaded || !movementData.canValidateMount());
      if (!uncertainMount) {
        updateAccumulatedOffset(bounds);
      }
      applyWebDeviation();
      if (IntaveControl.NO_TOLERANCE_PHYSICS) {
        if (verticalViolationIncrease > 1) {
          verticalViolationIncrease = 10000;
        }
        if (horizontalViolationIncrease > 1) {
          horizontalViolationIncrease = 10000;
        }
      }
      checkVelocity(bounds, onLadder, skipVLCalculation);
      applyMotionOverrides();
      checkSafeWalk();
      decayBuffers();
      updateExpectedMotion();
      calculateViolationIncrease(bounds, uncertainMount);

      BoundingBox currentBounds = checkBlockIntersection();
      updateViolationLevel();
      boolean offsetRequirement = violationLevelData.physicsOffset > OFFSET_THRESHOLD
        && (distance > 0.001 || web.horizontal > 0.001 || web.vertical > 0.001);
      logMovement();
      performMovementSanityChecks();

      boolean physicsFlag = offsetRequirement && !spectator && violationLevelIncrease > 0
        && (violationLevelData.physicsVL > 50 || !clientChunkLoaded);
      boolean setback = physicsFlag && handleViolation(tickSearch, currentBounds);
      finishMovement(setback);
      return physicsFlag;
    }

    private void prepare(Simulation simulation) {
      this.simulation = simulation;
      player = user.player();
      MetadataBundle meta = user.meta();
      spectator = player.getGameMode() == GameMode.SPECTATOR;
      bypass = user.trustFactor().atLeast(TrustFactor.BYPASS);
      AbilityMetadata abilityData = meta.abilities();
      blockStateAccess = user.blockCache();

      Motion offsetMotion = simulation.offsetMotion();
      keyForward = movementData.keyForward;
      keyStrafe = movementData.keyStrafe;
      flying = abilityData.flying();
      flightFallDamageImmune = abilityData.probablyFlying() || abilityData.allowFlying();

      receivedMotion.setTo(movementData.offsetMotionX(), movementData.offsetMotionY(), movementData.offsetMotionZ());
      predictedMotion.setTo(offsetMotion.motionX, offsetMotion.motionY, offsetMotion.motionZ);
      differenceX = predictedMotion.motionX - receivedMotion.motionX;
      differenceY = predictedMotion.motionY - receivedMotion.motionY;
      differenceZ = predictedMotion.motionZ - receivedMotion.motionZ;
      distance = MathHelper.hypot3d(differenceX, differenceY, differenceZ);
      receivedPosition.setX(movementData.positionX());
      receivedPosition.setY(movementData.positionY());
      receivedPosition.setZ(movementData.positionZ());
      clientChunkLoaded = meta.connection().hasClientChunk(receivedPosition.chunkX(), receivedPosition.chunkZ());
      previousPosition.setX(movementData.verifiedLastPositionX());
      previousPosition.setY(movementData.verifiedLastPositionY());
      previousPosition.setZ(movementData.verifiedLastPositionZ());
      actualMotion = simulation.actualMotion();
      unconfirmedTeleportFloor = !clientChunkLoaded && movementData.ticksPast(LONG_TELEPORT) == 1
        && movementData.simulator() == Simulators.PLAYER && matchesUnclippedFall();
    }

    private boolean matchesUnclippedFall() {
      // Before the destination chunk arrives, the client can travel the full pre-collision motion.
      return movementData.collidedVertically() && predictedMotion.isZero() && actualMotion.motionY < 0
        && receivedPosition.equals(previousPosition.add(actualMotion));
    }

    private void release() {
      player = null;
      blockStateAccess = null;
      simulation = null;
      webSetback = null;
      actualMotion = null;
      verticalTags.clear();
      horizontalTags.clear();
      velocityDetected = false;
      flyingJump = false;
      inUse.set(false);
    }

    private boolean updateClimbableState() {
      boolean onLadderCurrent = MovementCharacteristics.onClimbable(user,
        previousPosition.getX(), previousPosition.getY(), previousPosition.getZ());
      boolean onLadder = onLadderCurrent || movementData.onLadderLast;
      movementData.onLadderLast = onLadderCurrent;
      return onLadder;
    }

    private void calculateViolations(boolean onLadder, boolean skipVLCalculation) {
      boolean collidedWithEntity = movementData.collidedWithEntity();
      verticalViolationIncrease = skipVLCalculation ? 0 : evaluator.calculateVerticalViolationIncrease(
        user, movementData, predictedMotion.motionY,
        onLadder, collidedWithEntity, verticalTags
      );
      horizontalViolationIncrease = skipVLCalculation ? 0 : evaluator.calculateHorizontalViolationIncrease(
        user, movementData,
        predictedMotion.motionX, predictedMotion.motionZ,
        receivedMotion.motionX, receivedMotion.motionZ,
        onLadder, collidedWithEntity, horizontalTags
      );

      if (onLadder) {
        movementData.artificialFallDistance = 0;
      }
    }

    private LegacyWebContact.Deviation webDeviation(boolean onLadder) {
      LegacyWebContact contact = movementData.reportedWebContact;
      if (contact == null || !movementData.inWeb() || movementData.treatThisFlyPacketAsMovePacket
        || onLadder || movementData.collidedWithEntity() || !clientChunkLoaded) {
        return LegacyWebContact.Deviation.NONE;
      }
      return contact.evaluate(movementData, predictedMotion);
    }

    private void applyWebDeviation() {
      if (web.horizontal > 0) {
        horizontalViolationIncrease = Math.max(horizontalViolationIncrease, scoreHorizontalOverspeed(web.horizontal));
        horizontalTags.add(EvaluationTag.WEB);
      }
      if (web.vertical > 0) {
        verticalViolationIncrease = Math.max(verticalViolationIncrease, scoreVerticalDeviation(web.vertical, false));
        verticalTags.add(EvaluationTag.WEB);
      }
    }

    private void updateAccumulatedOffset(BoundingBox bounds) {
      boolean freeOfHorizontalColliders = Collision.nonePresent(user, movementData, bounds.growHorizontally(0.5));
      boolean freeOfVerticalColliders = Collision.nonePresent(user, movementData, bounds.growVertically(0.5));
      boolean movingFasterThanPredicted = Math.abs(receivedMotion.motionX) > Math.abs(predictedMotion.motionX) * 1.01 || Math.abs(receivedMotion.motionZ) > Math.abs(predictedMotion.motionZ) * 1.01;
      boolean movingSufficientlyFast = Math.abs(receivedMotion.motionX) > 0.03 || Math.abs(receivedMotion.motionZ) > 0.03;
      boolean noHorizontalTags = horizontalTags.isEmpty();
      double verticalFactor = freeOfVerticalColliders ? 3 : 2;
      double horizontalFactor = freeOfHorizontalColliders && movingFasterThanPredicted && movingSufficientlyFast && noHorizontalTags ? 3 : 1;
      if (horizontalViolationIncrease < 0.1) {
        horizontalFactor = 0;
      }
      if (verticalViolationIncrease < 0.1) {
        verticalFactor = 0;
      }
      double biasedDistance = MathHelper.hypot3d(differenceX * horizontalFactor, differenceY * verticalFactor, differenceZ * horizontalFactor);
      if (movementData.receivedFlyingPacketIn(2) && movementData.sentOffsetMotion().length() < 0.1) {
        biasedDistance = Math.max(0, biasedDistance - 0.03);
      }
      // The confirmed interval already includes this step. Count the larger discrepancy once.
      if (web != LegacyWebContact.Deviation.NONE) {
        double webHorizontal = web.horizontal * (freeOfHorizontalColliders ? 3 : 1);
        double webVertical = web.vertical * (freeOfVerticalColliders ? 3 : 2);
        biasedDistance = Math.max(biasedDistance, Math.hypot(webHorizontal, webVertical));
      }
      if (biasedDistance > 0 && appliedReduce()) {
        biasedDistance *= REDUCE_OFFSET_MULTIPLIER;
      }
      violationLevelData.physicsOffset += biasedDistance;
      violationLevelData.physicsOffset -= violationLevelData.physicsOffset > 0.6 ? 0.002 : 0.001;
      violationLevelData.physicsOffset -= movementData.ticksPast(ELYTRA_FLYING) < 3 ? 0.025 : 0;

      // clamp the offset
      if (violationLevelData.physicsOffset > 1.0) {
        violationLevelData.physicsOffset = 1.0;
      }
      if (violationLevelData.physicsOffset < 0) {
        violationLevelData.physicsOffset = 0;
      }
    }

    private void checkVelocity(BoundingBox bounds, boolean onLadder, boolean skipVLCalculation) {
      boolean checkVelocity = clientChunkLoaded
        && !skipVLCalculation
        && movementData.ticksPast(IN_WEB) > 5
        && !movementData.inWater()
        && !movementData.collidedWithEntity();
      if (checkVelocity && !movementData.gliding && movementData.ticksPast(EXTERNAL_VELOCITY) < 10 && !movementData.receivedFlyingPacketIn(2)) {
        boolean actuallyMoved = (Math.abs(predictedMotion.motionX) > 0.01 || Math.abs(predictedMotion.motionZ) > 0.01);

        boolean noCollisionOnHighVersion = !(protocol.cavesAndCliffsUpdate()
          && Collision.present(user, movementData, bounds.growHorizontally(0.3)));

        if (distance > 0.005 && horizontalViolationIncrease > 0.001 && !onLadder && noCollisionOnHighVersion) {
          if (actuallyMoved) {
            boolean aggressive = violationLevelData.physicsVelocityVL++ >= VELOCITY_VL_THRESHOLD || movementData.ticksPast(EXTERNAL_VELOCITY) == 0;
            if (aggressive || distance > 0.01) {
              if (aggressive) {
                horizontalViolationIncrease = Math.max(2, horizontalViolationIncrease);
                velocityDetected = true;
              }
              horizontalViolationIncrease *= 20.0;
            }
          } else {
            if (Math.abs(differenceY) < 0.015 && movementData.ticksPast(EXTERNAL_VELOCITY) < 2) {
              verticalViolationIncrease = 0;
            }
          }
        }
      }
    }

    private void applyMotionOverrides() {
      if (Math.abs(predictedMotion.motionX) < 0.1 && Math.abs(predictedMotion.motionZ) < 0.1
        && Math.abs(predictedMotion.motionY - movementData.jumpMotion()) < 0.05
        && differenceY > 0.01 && differenceY < 0.03
        && (movementData.lastOnGround() || movementData.onGround())) {
        flyingJump = true;
        verticalViolationIncrease = 0;

        movementData.endMotionYOverride = predictedMotion.motionY;
      }

      boolean expectProblems = movementData.ticksPast(ELYTRA_FLYING) <= 2 || movementData.ticksPast(IN_WATER) <= 2;

      if (distance > 0.01 && !expectProblems && (verticalViolationIncrease > 5 || horizontalViolationIncrease > 5)) {
        if (Math.abs(receivedMotion.motionX) > 0.15 && differenceX > 0.025) {
          movementData.endMotionXOverride = predictedMotion.motionX * 0.98;
        }
        if (Math.abs(receivedMotion.motionY) > 0.1 && differenceY > 0.1) {
          movementData.endMotionYOverride = (predictedMotion.motionY - 0.08) * 0.98;
        }
        if (Math.abs(receivedMotion.motionZ) > 0.15 && differenceZ > 0.025) {
          movementData.endMotionZOverride = predictedMotion.motionZ * 0.98;
        }
      }

      if (movementData.ticksPast(VEHICLE_ATTACHMENT) <= 1) {
        movementData.endMotionXOverride = 0;
        movementData.endMotionYOverride = 0;
        movementData.endMotionZOverride = 0;
      }
    }

    private void checkSafeWalk() {
      // TODO: 05/28/22 check if this worked, and deal with adjustments
      // trustfactor limit is just temporary
      boolean suspectSafeWalk = user.trustFactor().atOrBelow(TrustFactor.YELLOW);
      if (distance > 0.008 && suspectSafeWalk && movementData.ticksPast(BLOCK_PLACEMENT) <= 8 && horizontalViolationIncrease > 0.1 && !movementData.isSneaking()) {
        boolean smallMovement = (Math.abs(movementData.offsetMotionX()) < 0.08 || Math.abs(movementData.offsetMotionZ()) < 0.08) && movementData.onGround();
        if (smallMovement && !movementData.receivedFlyingPacketIn(3)) {
          horizontalViolationIncrease = Math.max(100, horizontalViolationIncrease * 50);
        }
      }
    }

    private void decayBuffers() {
      if (violationLevelData.physicsInsignificantBufferVL > 0) {
        violationLevelData.physicsInsignificantBufferVL -= 0.0008;
      }

      if (violationLevelData.physicsVelocityVL > 10) {
        violationLevelData.physicsVelocityVL = 10;
      }
      if (violationLevelData.physicsVelocityVL > 0) {
        violationLevelData.physicsVelocityVL -= 0.005;
      }
    }

    // Leniency and mitigation can use a second prediction. Distance still refers to the search result.
    private void updateExpectedMotion() {
      boolean significantDeviation = distance > 0.001;
      if (significantDeviation) {
        movementData.suspiciousMovement = true;
      }
      if (!significantDeviation || hasAirborneSneakVelocity()) {
        expectedMotion.setTo(predictedMotion);
        return;
      }

      Simulation prediction = movementData.inWeb()
        ? webSetbackSimulation()
        : simulateSetbackTick(IntaveControl.SETBACK_WITH_PRESSED_KEYS);
      expectedMotion.setTo(prediction.offsetMotion());
    }

    private boolean hasAirborneSneakVelocity() {
      return movementData.isSneaking() && !movementData.onGround() && movementData.sneakPatchVelocity != null;
    }

    private Simulation webSetbackSimulation() {
      if (webSetback == null) {
        // The simulator reuses its result. Keep the keyless tick through violation processing.
        webSetback = simulateSetbackTick(false).reusableCopy();
      }
      return webSetback;
    }

    Simulation simulateSetbackTick(boolean withPressedKeys) {
      Simulator simulator = Simulators.selectFor(movementData);
      MovementConfiguration config = withPressedKeys && simulator.affectedByMovementKeys()
        ? setbackKeypress() : MovementConfiguration.blank();
      return simulator.simulateTick(user, movementData.mutableBaseMotionCopy(), movementData.immutableView(), config);
    }

    private MovementConfiguration setbackKeypress() {
      // The selected branch already resolved packet input, including vehicle steering.
      MovementConfiguration selected = simulation.configuration();
      boolean hasPacketInput = protocol.sendsInputs() || movementData.legacyVehicleKeyInput;
      int forward = hasPacketInput ? selected.forward() : movementData.lastKeyForward;
      int strafe = hasPacketInput ? selected.strafe() : movementData.lastKeyStrafe;
      if (!selected.allowsKeypress(forward, strafe, inventory.inventoryOpen())) {
        return MovementConfiguration.blank();
      }
      return MovementConfiguration.blank().withKeypress(forward, strafe);
    }

    private void calculateViolationIncrease(BoundingBox bounds, boolean uncertainMount) {
      violationLevelIncrease = horizontalViolationIncrease + verticalViolationIncrease;
      if (spectator || movementData.simulator() == Simulators.HORSE || uncertainMount) {
        violationLevelIncrease = 0;
      }
      applyInsignificantMovementBuffer(bounds);

      if (violationLevelIncrease == 0 && violationLevelData.physicsVL > 0) {
        violationLevelData.physicsVL *= 0.990;
        violationLevelData.physicsVL -= 0.012;
      }
    }

    private void applyInsignificantMovementBuffer(BoundingBox bounds) {
      if (clientChunkLoaded && violationLevelData.physicsInsignificantBufferVL < 3 &&
        violationLevelData.physicsVL + violationLevelIncrease > 50 &&
        violationLevelIncrease > 0 && !movementData.inWeb() && !movementData.inWater() &&
        distance > 0.001
      ) {
        boolean predictedNoHorizontalMovement = Math.abs(expectedMotion.motionX) < 0.05 && Math.abs(expectedMotion.motionZ) < 0.05;
        boolean horizontalFasterThanExpected = Math.abs(expectedMotion.motionX) < Math.abs(receivedMotion.motionX) - 0.05 || Math.abs(expectedMotion.motionZ) < Math.abs(receivedMotion.motionZ) - 0.05;

        double gainMultiplier = 1;
        if (predictedNoHorizontalMovement) {
          gainMultiplier *= 1.5;
        }
        if (horizontalFasterThanExpected) {
          gainMultiplier *= 0.5;
        }
        boolean nothingNear = Collision.nonePresent(user, movementData, bounds.expand(0.5, 0.1, 0.5));

        if (Math.abs(differenceY) < 0.1 && receivedMotion.motionY < expectedMotion.motionY + 0.01 &&
          Math.abs(differenceX) < 0.15 * gainMultiplier && Math.abs(differenceZ) < 0.15 * gainMultiplier &&
          Math.abs(differenceX) + Math.abs(differenceZ) < 0.2 * gainMultiplier &&
          distance < 0.25 && nothingNear
        ) {
          violationLevelData.physicsInsignificantBufferVL += (distance < 0.05 ? 0.5 : 1);
          violationLevelIncrease = 0;
        }
      }
    }

    private BoundingBox checkBlockIntersection() {
      Position verifiedPosition = movementData.verifiedLastPosition();
      BoundingBox verifiedBoundingBox = BoundingBox.fromPosition(user, movementData, verifiedPosition);
      BoundingBox currentBoundingBox = BoundingBox.fromPosition(user, movementData, receivedPosition);

      boolean boundingBoxIntersectionLast = Collision.present(user, movementData, verifiedBoundingBox);
      boolean boundingBoxIntersectionCurrent = Collision.present(user, movementData, currentBoundingBox);
      boolean movedIntoBlock = !boundingBoxIntersectionLast && boundingBoxIntersectionCurrent;
      if (boundingBoxIntersectionCurrent && !spectator && !bypass) {
        List<BoundingBox> intersectionBoundingBoxesCurrent = Collision.__INVALID__resolveBoxes__OnlyForBoxIntersectionChecks__(user, currentBoundingBox);
        if (movedIntoBlock && !intersectionBoundingBoxesCurrent.isEmpty()) {
          correctBlockIntersection(verifiedPosition, intersectionBoundingBoxesCurrent);
        }
      }

      if (!boundingBoxIntersectionCurrent && !boundingBoxIntersectionLast) {
        movementData.currentlyInBlock = false;
      }
      if (spectator || violationLevelIncrease == 0 && !boundingBoxIntersectionCurrent) {
        movementData.setVerifiedPosition(receivedPosition);
      }
      return currentBoundingBox;
    }

    private void correctBlockIntersection(Position verifiedPosition, List<BoundingBox> intersections) {
      Violation violation = blockIntersectionViolation(intersections);
      if (!IntaveControl.IGNORE_CACHE_REFRESH_ON_SIMULATION_FAULT) {
        blockStateAccess.invalidateAll();
      }
      if (violation != null && check.enabled()) {
        Modules.violationProcessor().processViolation(violation);
      }
      if (!check.enabled()) {
        return;
      }
      CorrectionContext context = requestSetback("block_intersection");
      if (!context.isCancelled()) {
        movementData.invalidMovement = true;
        user.movementCorrection(PositionMoveRotation.withoutRotation(verifiedPosition, Motion.newEmpty()), context::applied);
      }
    }

    private CorrectionContext requestSetback(String reason) {
      CorrectionType type = user.protocolVersion() >= VER_1_21_2 && movementData.isInVehicle()
        ? CorrectionType.VEHICLE_SETBACK : CorrectionType.MOVEMENT_SETBACK;
      Correction correction = Correction.builderFor(Movement.class)
        .withType(type)
        .withReason(reason)
        .build();
      return Modules.correctionProcessor().processCorrection(user, correction);
    }

    private @Nullable Violation blockIntersectionViolation(List<BoundingBox> intersections) {
      Position center = intersections.get(0).center();
      BlockPosition position = center.toBlockPosition();
      boolean insideBorder = Collision.blockInsideBorder(movementData, center.getX(), center.getZ());
      boolean currentlyInOverride = blockStateAccess.currentlyInOverride(position.getX(), position.getY(), position.getZ());
      if (unconfirmedTeleportFloor && insideBorder && !currentlyInOverride) {
        return null;
      }

      Violation.Builder collision = Violation.builderFor(check).forPlayer(player);
      if (!insideBorder) {
        collision.withTranslatedMessage("violation.border");
      } else {
        Block block = VolatileBlockAccess.blockAccess(player.getWorld(), position);
        boolean altered = BlockTypeAccess.hasTranslation(user, BlockTypeAccess.typeAccess(block));
        Material type = VolatileBlockAccess.typeAccess(user, block.getLocation());
        String messageKey = currentlyInOverride
          ? (altered ? "violation.block.emulatedAltered" : "violation.block.emulated")
          : (altered ? "violation.block.altered" : "violation.block");
        collision.withTranslatedMessage(messageKey, shortenTypeName(type));
      }
      boolean multipleBoxes = intersections.size() > 1;
      String details = (multipleBoxes ? intersections.size() : "one") + " box" + (multipleBoxes ? "es" : "");
      return collision.withDetails(details).withVL(0).build();
    }

    private String shortenTypeName(Material type) {
      return type.name().toLowerCase().replace("_", "").replace("block", "");
    }

    private void updateViolationLevel() {
      if (violationLevelIncrease > 0) {
        boolean uncommonArea =
          movementData.collidedHorizontally
          || movementData.collidedWithEntity()
          || movementData.inWeb;
        if (uncommonArea) {
          violationLevelIncrease /= 2;
        } else if (protocol.aquaticUpdate()) {
          violationLevelIncrease /= 2;
        }
        violationLevelIncrease = Math.min(200.0, violationLevelIncrease);
        violationLevelIncrease = Math.max(1, violationLevelIncrease);
        if (clientChunkLoaded) {
          violationLevelData.physicsVL = MathHelper.minmax(0, violationLevelData.physicsVL + internalViolationIncrease(), 200);
          violationLevelData.physicsInvalidMovementsInRow += (distance < 0.01 ? 0.25 : (distance < 0.05 ? 0.5 : 1));
          if (violationLevelData.physicsVL > 20 && !IntaveControl.IGNORE_CACHE_REFRESH_ON_SIMULATION_FAULT) {
            blockStateAccess.invalidateAll();
          }
        }
      } else {
        if (violationLevelData.physicsInvalidMovementsInRow >= 0) {
          violationLevelData.physicsInvalidMovementsInRow *= 0.95;
          violationLevelData.physicsInvalidMovementsInRow -= movementData.sentOffsetMotion().horizontalLength() > 0.1 ? .15 : .05;
        }
        check.statisticApply(user, CheckStatistics::increasePasses);
      }
    }

    private void logMovement() {
      PacketLogging logging = Modules.tracker().packetLogging();
      logging.logSystemMessage(user, () -> "MOVEMENT PROCESS: " + receivedMotion.motionX + " " + receivedMotion.motionY
        + " " + receivedMotion.motionZ + " vl" + violationLevelData.physicsVL + " acc/off" + violationLevelData.physicsOffset
        + " d" + distance + " h/v:" + horizontalViolationIncrease + "/" + verticalViolationIncrease
        + " spec" + spectator + " fly" + flying + " " + verticalTags + " " + horizontalTags);
    }

    private void performMovementSanityChecks() {
      ViolationMetadata violationMetadata = user.meta().violationLevel();

      if ((Double.isNaN(violationMetadata.physicsOffset) || Double.isInfinite(violationMetadata.physicsOffset)) && FaultKicks.POSITION_FAULTS) {
        user.kick("Intolerable position fault (sanity check #3)");
      }

      if ((Double.isNaN(violationMetadata.physicsVL) || Double.isInfinite(violationMetadata.physicsVL)) && FaultKicks.POSITION_FAULTS) {
        user.kick("Intolerable position fault (sanity check #4)");
      }

      // check received motion NaN/Infinite
      if ((Double.isNaN(receivedMotion.motionX) || Double.isInfinite(receivedMotion.motionX)) && FaultKicks.POSITION_FAULTS) {
        user.kick("Intolerable position fault (sanity check #5)");
      }

      if ((Double.isNaN(receivedMotion.motionY) || Double.isInfinite(receivedMotion.motionY)) && FaultKicks.POSITION_FAULTS) {
        user.kick("Intolerable position fault (sanity check #6)");
      }

      if ((Double.isNaN(receivedMotion.motionZ) || Double.isInfinite(receivedMotion.motionZ)) && FaultKicks.POSITION_FAULTS) {
        user.kick("Intolerable position fault (sanity check #7)");
      }
    }

    private boolean handleViolation(TickSearch tickSearch, BoundingBox currentBoundingBox) {
      Violation violation = createViolation(tickSearch, currentBoundingBox);
      if (!check.enabled()) {
        return false;
      }
      ViolationContext violationContext = Modules.violationProcessor().processViolation(violation);
      if (!check.enabled() || !shouldSetback(violationContext, currentBoundingBox)) {
        return false;
      }

      CorrectionContext context = requestSetback(clientChunkLoaded ? "simulation_mismatch" : "unloaded_chunk");
      if (context.isCancelled()) {
        return false;
      }
      check.statisticApply(user, CheckStatistics::increaseFails);
      Simulation correction = movementData.inWeb() ? webSetbackSimulation() : simulation;
      user.movementCorrection(correction.setbackPosition(user, 0), context::applied);
      refreshNearbyBlocks();
      movementData.invalidMovement = true;
      return true;
    }

    private Violation createViolation(TickSearch tickSearch, BoundingBox currentBoundingBox) {
      String received = formatPosition(receivedMotion.motionX, receivedMotion.motionY, receivedMotion.motionZ);
      String expected = formatPosition(expectedMotion.motionX, expectedMotion.motionY, expectedMotion.motionZ);
      String actual = formatPosition(actualMotion.motionX, actualMotion.motionY, actualMotion.motionZ);

      // An unloaded chunk can trigger a flag and a correction without adding VL.
      if (!clientChunkLoaded) {
        violationLevelIncrease = 0;
      }

      String details = "Δ" + formatDouble(distance, 6)
        + " / \uD83D\uDD0D" + tickSearch.simulationCount();

      if (user.meta().protocol().flyingPacketsCausePositionUncertainty()) {
        details += "↧" + tickSearch.searchDepth();
      }

      if (movementData.forceCorrectReduce) {
        user.nerf(AttackNerfStrategy.BLOCKING, Movement.class, "46");
      }

      Map<String, String> granularDebugs = new LinkedHashMap<>();
      granularDebugs.put("received", received);
      granularDebugs.put("expected", expected);
      granularDebugs.put("actual", actual);
      granularDebugs.put("distance", formatDouble(distance, 3));
      if (web != LegacyWebContact.Deviation.NONE) {
        granularDebugs.put("web/ticks", Integer.toString(web.ticks));
        granularDebugs.put("web/excess-xz", formatDouble(web.horizontal, 6));
        granularDebugs.put("web/excess-y", formatDouble(web.vertical, 6));
      }
      granularDebugs.put("pose", movementData.pose().name());
      if (movementData.isInVehicle()) {
        granularDebugs.put("vehicle", movementData.isInVehicle() ? (movementData.isInRidingVehicle() ? "riding" : "passive") : "none");
      }
      granularDebugs.put("insig", formatDouble(violationLevelData.physicsInsignificantBufferVL, 1));
      granularDebugs.put("acc/off", formatDouble(violationLevelData.physicsOffset, 2));
      granularDebugs.put("chunk", clientChunkLoaded ? "LOADED" : "UNLOADED");
      granularDebugs.put("s/c v", MinecraftVersion.current().getVersion() + " / " + user.protocolVersion());
      BlockShape collShape = Collision.shape(user, movementData, currentBoundingBox);
      granularDebugs.put("coll", collShape.toString());
      granularDebugs.put("coll_out", collShape.outline().toCompactString());
      granularDebugs.put("simtgx", simulation.result().tagString());
      granularDebugs.put("config", simulation.configuration().toCompactString());
      granularDebugs.put("v/tags", MovementDebug.formatTags(verticalTags));
      granularDebugs.put("h/tags", MovementDebug.formatTags(horizontalTags));

      double vl = violationLevelIncrease / (violationLevelData.physicsVL >= 100 && !check.highToleranceMode() ? 20 : 50);
      return Violation.builderFor(check)
        .forPlayer(player)
        .withTranslatedMessage("violation.movement")
        .withDetails(details)
        .withGranulars(granularDebugs)
        .withVL(vl)
        .build();
    }

    private boolean shouldSetback(ViolationContext violationContext, BoundingBox currentBoundingBox) {
      boolean isMidAir = !movementData.onGround && !movementData.collidedHorizontally && !movementData.collidedVertically;
      double distanceMoved = MathHelper.hypot3d(movementData.offsetMotionX(), movementData.offsetMotionY(), movementData.offsetMotionZ());

      boolean counterThreat = violationContext.shouldCounterThreat();
      int setbackThreshold = check.setbackThreshold(player);
      boolean aboveThreshold = violationLevelData.physicsVL > setbackThreshold;
      boolean aboveAggressiveThreshold = violationLevelData.physicsVL >= Math.max(setbackThreshold, 150);

      double violationLevelAfter = violationContext.violationLevelAfter();

      boolean freeOfColliders = !Collision.nearSolidBlock(user, currentBoundingBox.grow(1));

      boolean setback = false;
      double manualOverrideDistance = 0;
      switch (check.mitigationStrategy()) {
        case AGGRESSIVE:
          setback = counterThreat || (!check.highToleranceMode() && aboveThreshold);
          manualOverrideDistance = 0.75;
          break;
        case CAREFUL:
          setback = counterThreat || (aboveThreshold && (violationLevelAfter > 20 || aboveAggressiveThreshold));
          if (receivedMotion.motionY > Math.max(0.42f, movementData.jumpMotion()) + 0.01) {
            setback = true;
          }
          manualOverrideDistance = 0.75;
          break;
        case LENIENT:
          setback = counterThreat || (aboveThreshold && (freeOfColliders || violationLevelIncrease > 50) && (violationLevelAfter > 30 || aboveAggressiveThreshold));
          if (receivedMotion.motionY > Math.max(0.42f, movementData.jumpMotion()) + 0.01) {
            setback = true;
          }
          manualOverrideDistance = 0.75;
          break;
        case BARELY:
          boolean airborneFlag = freeOfColliders && ((isMidAir && violationLevelAfter > 60) || (verticalViolationIncrease >= 100 && expectedMotion.motionY < 0 && violationLevelAfter >= 100));
          boolean velocityFlag = velocityDetected && violationLevelAfter > 30 && (verticalViolationIncrease >= 100 || horizontalViolationIncrease >= 100);
          setback =
            (distanceMoved > (violationLevelAfter > 80 ? 0.5 : 0.7) || violationLevelAfter > 200 || airborneFlag || velocityFlag)
              && counterThreat && (aboveAggressiveThreshold || violationLevelAfter > 200);
          manualOverrideDistance = 1;
          break;
        case SILENT:
          setback = false;
          manualOverrideDistance = 1.5;
          break;
      }

      if (distance > 5) {
        violationLevelData.lastMovementDebugRequest = System.currentTimeMillis();
      }

      if (setback && grantSetbackLeniency(violationLevelAfter)) {
        setback = false;
      }

      // Apply manual setback override when the deviation is greater than a certain amount of blocks
      if (distance > manualOverrideDistance) {
        setback = true;
      }

      if (!clientChunkLoaded) {
        setback = true;
      }

      if (user.justJoined()) {
        setback = true;
      }

      if (bypass) {
        setback = false;
      }

      if (Modules.physicsTestRecorder().isRecording(user)) {
        setback = false;
      }
      return setback;
    }

    private boolean grantSetbackLeniency(double violationLevelAfter) {
      if (!velocityDetected
        && Math.abs(expectedMotion.motionX - receivedMotion.motionX) < 0.25
        && Math.abs(expectedMotion.motionY - receivedMotion.motionY) < 0.25
        && Math.abs(expectedMotion.motionZ - receivedMotion.motionZ) < 0.25
        && distance < 0.4
        && movementData.ticksPast(BLOCK_PLACEMENT) >= 8
        && user.trustFactor().atLeast(TrustFactor.ORANGE)
        && violationLevelAfter < 100) {
        ViolationBufferStorage buffer = user.storageOf(ViolationBufferStorage.class);
        buffer.checkReset(check.name(), AVAILABLE_POINTS, TOTAL_RESET);
        return buffer.trySpendPoint(check.name(), BURST_WINDOW, BURST_CONGESTION);
      }
      return false;
    }

    private void refreshNearbyBlocks() {
      if (!check.refreshNearbyBlocksOnDetection()) {
        return;
      }
      BoundingBox box = BoundingBox.fromPosition(user, user.meta().movement(), previousPosition).grow(1.2);
      List<Position> positions = Collision.collectCollidingPositions(user, box, 16, Collectors.toList());
      if (!positions.isEmpty()) {
        Synchronizer.synchronize(user, new NearbyBlockRefresh(user.player(), positions));
      }
    }

    private void finishMovement(boolean setback) {
      if (setback && !protocol.combatUpdate() && simulation.wasSprinting()
        && System.currentTimeMillis() - movementData.lastSimulationSprintResetAttempt > 10_000
      ) {
        movementData.lastSimulationSprintResetAttempt = System.currentTimeMillis();
        user.refreshSprintState();
      }

      check.statisticApply(user, CheckStatistics::increaseTotal);

      if (violationLevelIncrease == 0 && violationLevelData.physicsVL < 1) {
        check.decrementViolationLevel(user);
      }

      violationLevelData.physicsVL = MathHelper.minmax(0, violationLevelData.physicsVL, 150);

      Pose pose = movementData.pose();
      if (movementData.onLadderLast || pose == Pose.FALL_FLYING || flightFallDamageImmune) {
        movementData.artificialFallDistance = 0;
      }

      if (movementData.inLava()) {
        movementData.artificialFallDistance *= 0.5F;
      }

      debug.display(pose, setback);
    }

    double verticalViolationIncrease() {
      return verticalViolationIncrease;
    }

    double horizontalViolationIncrease() {
      return horizontalViolationIncrease;
    }

    double violationLevelIncrease() {
      return violationLevelIncrease;
    }

    private boolean appliedReduce() {
      return simulation.environment().ticks(ATTACK_REDUCE_APPLIED) > 0;
    }

    double internalViolationIncrease() {
      // Keep the base increase for the reported violation and mitigation checks.
      return appliedReduce()
        ? Math.min(200.0, violationLevelIncrease * REDUCE_INTERNAL_VL_MULTIPLIER)
        : violationLevelIncrease;
    }

    boolean velocityDetected() {
      return velocityDetected;
    }

    boolean flyingJump() {
      return flyingJump;
    }
  }
}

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

package de.jpx3.intave.check.movement;

import de.jpx3.intave.IntavePlugin;
import ac.intave.access.check.MitigationStrategy;
import de.jpx3.intave.annotate.DispatchTarget;
import de.jpx3.intave.block.access.VolatileBlockAccess;
import de.jpx3.intave.block.collision.modifier.PowderSnowCollisionModifier;
import de.jpx3.intave.block.type.BlockTypeAccess;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.CheckViolationLevelDecrementer;
import de.jpx3.intave.check.movement.environment.PostTickSimulation;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.check.movement.evaluation.DefaultSimulationEvaluator;
import de.jpx3.intave.check.movement.evaluation.SimulationEvaluator;
import de.jpx3.intave.check.movement.search.RedoSimulationSearch;
import de.jpx3.intave.check.movement.search.SimulationSearch;
import de.jpx3.intave.check.movement.search.ThreeTickSimulationSearch;
import de.jpx3.intave.check.movement.search.TickSearch;
import de.jpx3.intave.check.movement.simulator.Simulation;
import de.jpx3.intave.check.movement.simulator.Simulator;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.check.movement.validation.MovementValidation;
import de.jpx3.intave.diagnostic.KeyPressStudy;
import de.jpx3.intave.diagnostic.timings.Timings;
import de.jpx3.intave.math.Hypot;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.player.ActionBar;
import de.jpx3.intave.player.ItemProperties;
import de.jpx3.intave.player.collider.Colliders;
import de.jpx3.intave.player.collider.simple.SimpleColliderResult;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.*;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static de.jpx3.intave.check.movement.environment.MoveMetric.*;
import static de.jpx3.intave.check.movement.search.PostTickMotionType.SENT_OFFSET_MOTION;
import static de.jpx3.intave.check.movement.search.PostTickMotionType.SIMULATED_MOTION;

public final class Movement extends Check {
  public static final int ITEM_USE_FAILURE_LIMIT = 2;

  private static final Correction CLOSE_INVENTORY = Correction.builderFor(Movement.class)
    .withType(CorrectionType.INVENTORY_MODIFICATION)
    .withReason("close_inventory")
    .build();

  private static final Correction RESET_ITEM = Correction.builderFor(Movement.class)
    .withType(CorrectionType.ITEM_USE_PREVENTION)
    .withReason("movement_discrepancy")
    .build();

  private static final double VL_DECREMENT_PER_VALID_MOVE = 0.08;

  private final CheckViolationLevelDecrementer decrementer;
  private final ThreeTickSimulationSearch positionlessSearch;
  private final SimulationSearch simulationSearch;
  private final MovementValidation validation;
  private final MovementSettings settings;

  public Movement() {
    super("Movement", "movement");
    this.decrementer = new CheckViolationLevelDecrementer(this, VL_DECREMENT_PER_VALID_MOVE * 20);
    this.settings = new MovementSettings(configuration().settings());

    SimulationEvaluator evaluator = new DefaultSimulationEvaluator();
    this.positionlessSearch = new ThreeTickSimulationSearch(settings.enforceItemSlowdown());
    this.simulationSearch = RedoSimulationSearch.of(positionlessSearch, evaluator);
    this.validation = new MovementValidation(this, evaluator);

    setDefaultMitigationStrategy(MitigationStrategy.CAREFUL);
  }

  @Override
  public void onViolation(User user) {
    user.meta().violationLevel().denyPlacementAndAttacksUntilNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(500);
    if (settings.closeInventory() && user.meta().inventory().inventoryOpen()) {
      Modules.correctionProcessor().apply(user, CLOSE_INVENTORY, user::closeInventory);
    }
  }

  @DispatchTarget
  public void receiveMovement(User user, boolean withMovement, boolean withRotation) {
    try {
      simulateMovement(user, withMovement, withRotation);
    } catch (Exception failure) {
      kickForMovementFailure(user, "Exception while simulating movement");
      throw failure;
    }
  }

  private void simulateMovement(User user, boolean withMovement, boolean withRotation) {
    MovementMetadata movementData = user.meta().movement();
    Simulator simulator = Simulators.selectFor(movementData);
    movementData.setSimulator(simulator);
    movementData.setStepHeight(simulator.stepHeight(user));

    Motion previousBaseMotion = movementData.mutableBaseMotionCopy();

    movementData.treatThisFlyPacketAsMovePacket = false;

    Timings.CHECK_PHYSICS_PROC.start();
    TickSearch tickSearch = simulationSearch.greedyFuzzyTickSearch(user, movementData.mutableView(), simulator);
    Simulation simulation = tickSearch.simulation();

    if (simulation == Simulation.invalid()) {
      throw new IllegalStateException("Invalid simulation result");
    }

    // The search can select a branch with a different environment from its initial view.
    SimulationEnvironment simulationEnvironment = simulation.environment();

    KeyPressStudy.enterKeyPressFrom(simulation.configuration());
    double flyingLimit = user.meta().protocol().flyingPacketUncertaintyRadius();
    if (!withMovement && !simulationEnvironment.tryMoveReinterpretation(simulation, flyingLimit)) {
      Timings.CHECK_PHYSICS_PROC.stop();
      advancePositionlessTick(user, simulation, previousBaseMotion);
      return;
    }

    simulationEnvironment.commitTo(movementData);
    movementData.assumeOccurred(simulation);

    Timings.CHECK_PHYSICS_EVAL.start();
    boolean physicsFlag = validation.validate(user, tickSearch);
    checkNoSlowdownState(user, tickSearch, physicsFlag);
    Timings.CHECK_PHYSICS_EVAL.stop();
    Timings.CHECK_PHYSICS_PROC.stop();

    if (withRotation) {
      if (movementData.rotationYaw != movementData.lastRotationYaw || movementData.rotationPitch != movementData.lastRotationPitch) {
        movementData.lastRotation = System.currentTimeMillis();
      }
    }
    movementData.lastKeyStrafe = simulation.configuration().strafe();
    movementData.lastKeyForward = simulation.configuration().forward();
    if (movementData.ticksPast(RIPTIDE_SPIN) > 40) {
      movementData.highestLocalRiptideLevel = 0;
    }
    movementData.inactiveTick(RIPTIDE_SPIN);
  }

  @DispatchTarget
  public void advanceSilentMotionReset(User user) {
    try {
      simulateSilentMotionReset(user);
    } catch (Exception failure) {
      kickForMovementFailure(user, "Exception while simulating a motion reset");
      throw failure;
    }
  }

  private void simulateSilentMotionReset(User user) {
    MovementMetadata movement = user.meta().movement();
    Simulator simulator = Simulators.selectFor(movement);
    if (simulator != Simulators.PLAYER || movement.flying() || !user.meta().protocol().sendsInputs()) {
      return;
    }
    // A velocity reset can leave the player still for one tick. Gravity already acts
    // on that tick, even though LocalPlayer.sendPosition has nothing to send.
    SimulationEnvironment start = movement.mutableView();
    start.setLastPosition(movement.position());
    start.setLastRotation(movement.rotation());
    Simulation simulation = positionlessSearch.positionlessFlyingPacketSearch(user, start, simulator);
    if (simulation == Simulation.invalid() || !simulation.offsetMotion().isZero()
      || simulation.result().onGround() != movement.onGround()
      || simulation.result().collidedHorizontally() != movement.collidedHorizontally()) {
      return;
    }
    SimulationEnvironment result = simulation.environment();
    result.assumeOccurred(simulation);
    result.setPostTickMotionCandidates(simulationSearch.afterTickMotionCandidates(
      user, result, simulator, result.position(), SIMULATED_MOTION
    ));
    result.commitTo(movement);
  }

  private void advancePositionlessTick(User user, Simulation simulation, Motion previousBaseMotion) {
    MovementMetadata movementData = user.meta().movement();
    SimulationEnvironment simulationEnvironment = simulation.environment();
    // A rotation/ground-only packet is still a real client tick. Preserve the
    // selected branch's base-tick transition and advance sprint provenance even
    // though its speculative movement is discarded. With no position delta to
    // distinguish histories, retained motions follow that selected state branch.
    movementData.setFlying(simulationEnvironment.flying());
    movementData.setFlyingDisablePending(simulationEnvironment.flyingDisablePending());
    movementData.setLegacyItemUseSlotSwitchPending(
      simulationEnvironment.legacyItemUseSlotSwitchPending()
    );
    movementData.setLegacyItemUseReleaseUncertain(
      simulationEnvironment.legacyItemUseReleaseUncertain()
    );
    movementData.setLegacyItemUseForcedReleaseApplied(
      simulationEnvironment.legacyItemUseForcedReleaseApplied()
    );
    movementData.setSwimming(simulationEnvironment.isSwimming());
    movementData.setLastMovementConfiguration(simulation.configuration());
    List<PostTickSimulation> advancedCandidates = new ArrayList<>();
    for (PostTickSimulation candidate : movementData.postTickMotionCandidates()) {
      advancedCandidates.add(new PostTickSimulation(
        candidate.motion(), simulation.configuration().isSprinting()
      ));
    }
    movementData.setPostTickMotionCandidates(advancedCandidates);
    movementData.setBaseMotion(previousBaseMotion);
    updateOnGroundIfFlying(user);
  }

  @DispatchTarget
  public void endMovement(User user, boolean hasMovement, boolean hasRotation) {
    try {
      simulateAfterMovement(user, hasMovement);
    } catch (Exception failure) {
      kickForMovementFailure(user, "Exception while simulating after movement");
      throw failure;
    }
  }

  private void kickForMovementFailure(User user, String reason) {
    // The kick is scheduled. Reject later moves and let PacketPerfect abort this frame
    // by propagating the original exception, including during AFTER dispatch.
    user.meta().movement().movementCheckFailed = true;
    user.kick(reason);
  }

  private void simulateAfterMovement(User user, boolean hasMovement) {
    MovementMetadata movementData = user.meta().movement();
    Simulator simulator = movementData.simulator();
    if (hasMovement) {
      if (movementData.ticksPast(VELOCITY) == 0) {
        if (movementData.physicsJumped && movementData.lastVelocityApplicableForJumpDenial()) {
          movementData.physicsJumpedOverrideVL++;
        } else if (movementData.physicsJumpedOverrideVL > 0) {
          movementData.physicsJumpedOverrideVL = Math.max(0, movementData.physicsJumpedOverrideVL - 0.5);
        }
      }

      List<PostTickSimulation> candidates = simulationSearch.afterTickMotionCandidates(
        user, movementData, simulator, movementData.position(), SENT_OFFSET_MOTION
      );
      movementData.setPostTickMotionCandidates(candidates);
      Motion afterBaseMotion = movementData.mutableBaseMotionCopy();

      PacketLogging logging = Modules.tracker().packetLogging();
      logging.logSystemMessage(user, () -> "MOTION LOGIC: Base afterTickMotion override: " + afterBaseMotion.motionX + " " + afterBaseMotion.motionY + " " + afterBaseMotion.motionZ);
      movementData.inactiveTick(
        FLYING_PACKET_ACCURATE,
        FLYING_PACKET_CLIENT,
        NEARBY_COLLISION_INACCURACY,
        ENTITY_USE,
        WATERFLOW_PUSH,
        SLIME_BLOCK
      );
      if (movementData.onGround()) {
        movementData.resetPhysicsPacketRelinkFlyVL();
      }
      Material type = VolatileBlockAccess.typeAccess(user, movementData.position());
      boolean climbingInPowderSnow = type == BlockTypeAccess.POWDER_SNOW && PowderSnowCollisionModifier.canWalkOnPowderSnow(user);
      movementData.tick(IN_POWDER_SNOW, climbingInPowderSnow);
      movementData.inactiveTick(EDGE_SNEAKING_TICK_GRANTS);
    } else if (movementData.treatThisFlyPacketAsMovePacket) {
      // Only a reconstructed move has a displacement. Otherwise keep the candidates
      // retained by advancePositionlessTick, even when the player turned.
      Motion usedMotion = movementData.sentOffsetMotion().copiedOverrideIfNotNaN(
        movementData.endMotionXOverride,
        movementData.endMotionYOverride,
        movementData.endMotionZOverride
      );
      Position newPosition = movementData.lastPosition().mutable().add(usedMotion);
      List<PostTickSimulation> candidates = simulationSearch.afterTickMotionCandidates(
        user, movementData, simulator, newPosition, SENT_OFFSET_MOTION
      );
      movementData.setPostTickMotionCandidates(candidates);
    }
    movementData.endMotionXOverride = Double.NaN;
    movementData.endMotionYOverride = Double.NaN;
    movementData.endMotionZOverride = Double.NaN;
  }

  @DispatchTarget
  public void updateOnGroundIfFlying(User user) {
    MovementMetadata movementData = user.meta().movement();
    double physicsMotionX = movementData.baseMotionX;
    double physicsMotionY = movementData.baseMotionY;
    double physicsMotionZ = movementData.baseMotionZ;
    if (Math.abs(physicsMotionX) < movementData.resetMotion()) {
      physicsMotionX = 0;
    }
    if (Math.abs(physicsMotionY) < movementData.resetMotion()) {
      physicsMotionY = 0;
    }
    if (Math.abs(physicsMotionZ) < movementData.resetMotion()) {
      physicsMotionZ = 0;
    }
    double motionX = physicsMotionX * 0.91f;
    double motionY = (physicsMotionY - 0.08) * 0.98f;
    double motionZ = physicsMotionZ * 0.91f;
    SimpleColliderResult colliderResult = Colliders.simplifiedCollision(
      user, movementData,
      movementData.verifiedLastPositionX, movementData.verifiedLastPositionY, movementData.verifiedLastPositionZ,
      motionX, motionY, motionZ
    );
    movementData.onGround = colliderResult.onGround();
  }

  private void checkNoSlowdownState(User user, TickSearch search, boolean physicsFlag) {
    boolean debugItemUse = user.receives(MessageChannel.DEBUG_ITEM_USE);
    InventoryMetadata inventoryData = user.meta().inventory();
    boolean handActive = inventoryData.handActive();
    if (!handActive && !debugItemUse) {
      return;
    }

    MetadataBundle meta = user.meta();
    MovementMetadata movementData = meta.movement();

    boolean selectedDelayedLegacySlotSwitch = !meta.protocol().combatUpdate()
      && !search.simulation().configuration().isHandActive()
      && search.simulation().environment().legacyItemUseSlotSwitchPending();
    // Once the slot-switch allowance is spent the search only evaluates slowed movement.
    boolean slotSwitchExhausted = settings.enforceItemSlowdown()
      && inventoryData.activeHand() == PlayerHand.MAIN_HAND
      && movementData.handItemSimulationFails >= ITEM_USE_FAILURE_LIMIT;
    boolean movementProvesHandIsInactive = meta.protocol().combatUpdate() && !slotSwitchExhausted
      ? search.itemUseImpossible(0.001)
      : !selectedDelayedLegacySlotSwitch && search.requiredItemUseImpossible(0.001);
    if (handActive && selectedDelayedLegacySlotSwitch) {
      movementData.handItemSimulationFails++;
    }
    if (handActive && movementProvesHandIsInactive) {
      boolean suspiciousPacketPattern = inventoryData.suspiciousNoSlowdownPacketPatternThisTick();
      double horizontalSpeed = Hypot.fast(movementData.offsetMotionX(), movementData.offsetMotionZ());
      int ticksSinceTeleport = movementData.ticksPast(TELEPORT);
      boolean releaseHandConditions = horizontalSpeed > 0.3 || ticksSinceTeleport >= 2;
      boolean itemIsBow = ItemProperties.isBow(inventoryData.activeItemType());
      boolean ignoredSlowdown = releaseHandConditions && (!itemIsBow || inventoryData.handActiveTicks > 3);
      boolean noSlowdownFlag = shouldFlagNoSlowdown(
        suspiciousPacketPattern, ignoredSlowdown, movementData.handItemSimulationFails
      );
      boolean requestsReset = settings.resetItemUsage() && shouldRequestItemUseReset(
        physicsFlag || noSlowdownFlag,
        ignoredSlowdown,
        movementData.handItemSimulationFails
      ) && horizontalSpeed > 0.1;

      if (debugItemUse && user.hasPlayer()) {
        ActionBar.sendActionBar(user.player(), ChatColor.GOLD + "IU " + ChatColor.GRAY
          + "p:" + coloredPermission(inventoryData.itemUsePermissionDebug())
          + " a:" + bit(true) + " x:" + bit(true)
          + " v:" + ChatColor.YELLOW + MathHelper.formatDouble(horizontalSpeed, 4) + ChatColor.GRAY
          + " tp:" + ticksSinceTeleport
          + " b:" + bit(itemIsBow) + " t:" + inventoryData.handActiveTicks
          + " rel:" + bit(releaseHandConditions)
          + " ign:" + bit(ignoredSlowdown) + " f:" + coloredCount(movementData.handItemSimulationFails)
          + " pkt:" + bit(suspiciousPacketPattern) + " ns:" + bit(noSlowdownFlag)
          + " phy:" + bit(physicsFlag) + " rst:" + bit(requestsReset));
      }

      if (ignoredSlowdown) {
        movementData.handItemSimulationFails++;
      }
      if (requestsReset) {
        meta.inventory().lastFoodConsumptionBlockRequest = System.currentTimeMillis();
        meta.inventory().releaseItemNextTick(RESET_ITEM);
        user.refreshSprintState();

        if (debugItemUse) {
          user.sendMessage(IntavePlugin.prefix() + "Requesting item usage reset as " + ChatColor.RED + "movement/state discrepancy ");
        }
      }
    } else if (debugItemUse && user.hasPlayer()) {
      ActionBar.sendActionBar(user.player(), ChatColor.GOLD + "IU " + ChatColor.GRAY
        + "p:" + coloredPermission(inventoryData.itemUsePermissionDebug())
        + " a:" + bit(handActive)
        + " x:" + bit(movementProvesHandIsInactive)
        + " t:" + inventoryData.handActiveTicks
        + " f:" + coloredCount(movementData.handItemSimulationFails));
    }
  }

  private static boolean shouldRequestItemUseReset(
    boolean physicsFlag,
    boolean ignoredSlowdown,
    int itemUseSimulationFailures
  ) {
    return physicsFlag && ignoredSlowdown && itemUseSimulationFailures >= ITEM_USE_FAILURE_LIMIT;
  }

  private static boolean shouldFlagNoSlowdown(
    boolean suspiciousPacketPattern,
    boolean ignoredSlowdown,
    int itemUseSimulationFailures
  ) {
    return suspiciousPacketPattern && ignoredSlowdown
      && itemUseSimulationFailures >= ITEM_USE_FAILURE_LIMIT;
  }

  private static String bit(boolean value) {
    return (value ? ChatColor.GREEN : ChatColor.RED) + (value ? "1" : "0") + ChatColor.GRAY;
  }

  private static String coloredCount(int value) {
    return (value > 0 ? ChatColor.RED : ChatColor.GREEN) + Integer.toString(value) + ChatColor.GRAY;
  }

  private static String coloredPermission(String permission) {
    ChatColor color;
    switch (permission) {
      case "A":
        color = ChatColor.GREEN;
        break;
      case "S":
        color = ChatColor.YELLOW;
        break;
      case "R":
        color = ChatColor.AQUA;
        break;
      case "N":
        color = ChatColor.RED;
        break;
      default:
        color = ChatColor.DARK_GRAY;
        break;
    }
    return color + permission + ChatColor.GRAY;
  }

  public int setbackThreshold(Player player) {
    return trustFactorSetting("pa-override-threshold", player);
  }

  public void decrementViolationLevel(User user) {
    decrementer.decrement(user, VL_DECREMENT_PER_VALID_MOVE);
  }

  public boolean highToleranceMode() {
    return settings.highToleranceMode();
  }

  public boolean refreshNearbyBlocksOnDetection() {
    return settings.refreshNearbyBlocks();
  }

  @Override
  public boolean enabled() {
    return true;
  }

  @Override
  public boolean performLinkage() {
    return true;
  }
}

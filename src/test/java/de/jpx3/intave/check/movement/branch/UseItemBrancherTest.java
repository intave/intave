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

package de.jpx3.intave.check.movement.branch;


import de.jpx3.intave.check.movement.environment.MockSimulationEnvironment;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.item.ItemComponentPatch;
import de.jpx3.intave.item.ItemComponentValue;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.player.ItemProperties;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.InventoryMetadata;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ProtocolVersions;
import org.bukkit.Location;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setOffhandItem;
import static org.junit.jupiter.api.Assertions.*;

@SuppressWarnings("deprecation")
final class UseItemBrancherTest {
  @BeforeAll
  static void setUpItems() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    ItemProperties.setup();
  }

  @Test
  void minecraft18InactiveHandProducesOnlyInactiveMovement() {
    User user = minecraft18UserWithSwordInSlot(0);

    List<MovementSearchBranch> branches = branches(user, false);

    assertEquals(1, branches.size());
    assertFalse(branches.get(0).moveConfig().isHandActive());
  }

  @Test
  void disablingEnforcementAllowsUnslowedMovementWithoutConsumingASlotSwitch() {
    for (int protocol : new int[] {
      ProtocolVersions.VER_1_8, ProtocolVersions.VER_1_9,
      ProtocolVersions.VER_1_14, ProtocolVersions.VER_1_21_11
    }) {
      User user = protocol == ProtocolVersions.VER_1_8
        ? minecraft18UserWithSwordInSlot(0) : modernUserWithBow(protocol);
      user.meta().inventory().activateHand(PlayerHand.MAIN_HAND);
      user.meta().inventory().tickComplete();
      SimulationEnvironment environment = environment(user);
      environment.setLegacyItemUseSlotSwitchPending(true);

      List<MovementSearchBranch> enforced = branches(user, true, environment, 1, 0);
      assertTrue(enforced.stream().allMatch(branch -> branch.moveConfig().isHandActive()));

      List<MovementSearchBranch> disabled = branches(user, true, environment, 1, 0, false);
      assertTrue(disabled.stream().anyMatch(branch -> branch.moveConfig().isHandActive()));
      MovementSearchBranch unslowed = disabled.stream()
        .filter(branch -> !branch.moveConfig().isHandActive()).findFirst().orElseThrow();
      assertTrue(unslowed.isSprinting());
      assertTrue(unslowed.modifiedImmutableView(environment).legacyItemUseSlotSwitchPending());
      assertTrue(user.meta().inventory().handActive());
    }
  }

  @Test
  void modernSameTypeSlotSwitchKeepsSlowedMovementBeyondTheFirstTick() {
    User user = modernUserWithBow(ProtocolVersions.VER_1_20_5);
    setHotbarItem(user, 2, "bow");
    InventoryMetadata inventory = user.meta().inventory();
    inventory.activateHand(PlayerHand.MAIN_HAND);
    inventory.receiveHeldItemSlot(2);
    inventory.updateSlotSwitch();

    for (int tick = 0; tick < 4; tick++) {
      inventory.tickComplete();
      assertTrue(branches(user, false, environment(user), 1, 0).stream()
        .anyMatch(branch -> branch.moveConfig().isHandActive()), "tick " + tick);
    }
  }

  @Test
  void minecraft18ForcedReleaseRemainsBranchableUntilMovementResolvesIt() {
    User user = minecraft18UserWithSwordInSlot(0);
    SimulationEnvironment environment = environment(user);
    environment.setLegacyItemUseReleaseUncertain(true);

    List<MovementSearchBranch> branches = branches(user, true, environment);

    assertEquals(2, branches.size());
    assertTrue(branches.get(0).moveConfig().isHandActive());
    assertFalse(branches.get(0).moveConfig().isSprinting());
    assertTrue(
      branches.get(0).modifiedImmutableView(environment)
        .legacyItemUseReleaseUncertain()
    );
    assertFalse(branches.get(1).moveConfig().isHandActive());
    assertFalse(
      branches.get(1).modifiedImmutableView(environment)
        .legacyItemUseReleaseUncertain()
    );
    assertTrue(
      branches.get(1).modifiedImmutableView(environment)
        .legacyItemUseForcedReleaseApplied()
    );

    branches.get(1).modifiedMutableView(environment).commitTo(environment);
    assertFalse(environment.legacyItemUseReleaseUncertain());
    assertTrue(environment.legacyItemUseForcedReleaseApplied());
  }

  @Test
  void minecraft18AppliedForcedReleaseOverridesStaleTrackedUse() {
    User user = minecraft18UserWithSwordInSlot(0);
    user.meta().inventory().activateHand();
    SimulationEnvironment environment = environment(user);
    environment.setLegacyItemUseForcedReleaseApplied(true);

    List<MovementSearchBranch> branches = branches(user, true, environment);

    assertEquals(1, branches.size());
    assertFalse(branches.get(0).moveConfig().isHandActive());
  }

  @Test
  void minecraft18DoesNotInferUseFromAnotherHotbarSlot() {
    User user = minecraft18UserWithSwordInSlot(1);

    List<MovementSearchBranch> branches = branches(user, false);

    assertEquals(1, branches.size());
    assertFalse(branches.get(0).moveConfig().isHandActive());
  }

  @Test
  void minecraft18ActiveHandProducesOnlyActiveMovement() {
    User user = minecraft18UserWithSwordInSlot(0);
    user.meta().inventory().activateHand();

    List<MovementSearchBranch> branches = branches(user, false);

    assertEquals(1, branches.size());
    assertTrue(branches.get(0).moveConfig().isHandActive());
  }

  @Test
  void minecraft18EstablishedUsePermitsOneDelayedSlotSwitchTransition() {
    User user = minecraft18UserWithSwordInSlot(0);
    user.meta().inventory().activateHand();
    user.meta().inventory().tickComplete();
    SimulationEnvironment environment = environment(user);

    List<MovementSearchBranch> branches = branches(user, false, environment, 1, 0);

    assertEquals(2, branches.size());
    assertTrue(branches.get(0).moveConfig().isHandActive());
    assertFalse(branches.get(1).moveConfig().isHandActive());
    assertTrue(
      branches.get(1).modifiedImmutableView(environment)
        .legacyItemUseSlotSwitchPending()
    );

    branches.get(1).modifiedMutableView(environment).commitTo(environment);
    assertTrue(environment.legacyItemUseSlotSwitchPending());
  }

  @Test
  void minecraft18DoesNotPermitAnotherUnconfirmedSlotSwitchTransition() {
    User user = minecraft18UserWithSwordInSlot(0);
    user.meta().inventory().activateHand();
    user.meta().inventory().tickComplete();
    SimulationEnvironment environment = environment(user);
    environment.setLegacyItemUseSlotSwitchPending(true);

    List<MovementSearchBranch> branches = branches(user, false, environment);

    assertEquals(1, branches.size());
    assertTrue(branches.get(0).moveConfig().isHandActive());
    assertFalse(
      branches.get(0).modifiedImmutableView(environment)
        .legacyItemUseSlotSwitchPending()
    );
  }

  @Test
  void repeatedUnconfirmedSlotSwitchTransitionsAreBlockedAfterTwoFailures() {
    for (int protocol : new int[]{ProtocolVersions.VER_1_8, ProtocolVersions.VER_1_21_4}) {
      User user = protocol == ProtocolVersions.VER_1_8
        ? minecraft18UserWithSwordInSlot(0) : modernUserWithBow(protocol);
      user.meta().inventory().activateHand(PlayerHand.MAIN_HAND);
      user.meta().inventory().tickComplete();
      user.meta().movement().handItemSimulationFails = 2;

      List<MovementSearchBranch> branches = branches(user, false, environment(user), 1, 0);

      assertEquals(1, branches.size(), "protocol " + protocol);
      assertTrue(branches.get(0).moveConfig().isHandActive(), "protocol " + protocol);
    }
  }

  @Test
  void minecraft18DoesNotConsumeSlotSwitchWithoutObservableInput() {
    User user = minecraft18UserWithSwordInSlot(0);
    user.meta().inventory().activateHand();
    user.meta().inventory().tickComplete();
    SimulationEnvironment environment = environment(user);

    List<MovementSearchBranch> branches = branches(user, false, environment);

    assertEquals(1, branches.size());
    assertTrue(branches.get(0).moveConfig().isHandActive());
    assertFalse(
      branches.get(0).modifiedImmutableView(environment)
        .legacyItemUseSlotSwitchPending()
    );
  }

  @Test
  void minecraft18HeldItemPacketConfirmsPendingSlotSwitchTransition() {
    User user = minecraft18UserWithSwordInSlot(0);
    user.meta().movement().setLegacyItemUseSlotSwitchPending(true);

    user.meta().inventory().receiveHeldItemSlot(1);

    assertFalse(user.meta().movement().legacyItemUseSlotSwitchPending());
  }

  @Test
  void minecraft18RepeatedHeldItemPacketDoesNotConfirmSlotSwitchTransition() {
    User user = minecraft18UserWithSwordInSlot(0);
    user.meta().movement().setLegacyItemUseSlotSwitchPending(true);

    user.meta().inventory().receiveHeldItemSlot(0);

    assertTrue(user.meta().movement().legacyItemUseSlotSwitchPending());
  }

  @Test
  void minecraft18ActiveUseAppliesPointTwoInputMultiplier() {
    User user = minecraft18UserWithSwordInSlot(0);
    user.meta().inventory().activateHand();
    SimulationEnvironment environment = environment(user);

    List<MovementSearchBranch> branches = branches(user, false, environment);

    SimulationEnvironment activeEnvironment = branches.get(0).modifiedImmutableView(environment);
    assertEquals(0.2F, activeEnvironment.itemUseSpeedMultiplier());
  }

  @Test
  void minecraft18ActiveUseStopsSprintingWithoutDroppingSlowdown() {
    User user = minecraft18UserWithSwordInSlot(0);
    user.meta().inventory().activateHand();
    SimulationEnvironment environment = environment(user);

    List<MovementSearchBranch> branches = branches(user, true, environment);

    assertEquals(1, branches.size());
    assertTrue(branches.get(0).moveConfig().isHandActive());
    assertFalse(branches.get(0).moveConfig().isSprinting());
    assertEquals(
      0.2F,
      branches.get(0).modifiedImmutableView(environment).itemUseSpeedMultiplier()
    );
  }

  @Test
  void forcedReleaseRetainsSlowdownOnlyUntilTheCurrentTickEnds() {
    for (User user : List.of(minecraft18UserWithSwordInSlot(0), modernUserWithBow(ProtocolVersions.VER_1_21_4))) {
      var inventory = user.meta().inventory();
      assertTrue(inventory.activateHandIfUsable(PlayerHand.MAIN_HAND));
      inventory.tickComplete();
      assertNotNull(inventory.resetActiveHand());
      assertFalse(inventory.handActive());
      inventory.clearItemUseTickTransitions();

      var environment = environment(user);
      var current = branches(user, true, environment, 1, 0);
      assertEquals(1, current.size());
      assertTrue(current.get(0).moveConfig().isHandActive());
      assertFalse(current.get(0).isSprinting());
      assertEquals(0.2F, current.get(0).modifiedImmutableView(environment).itemUseSpeedMultiplier());

      inventory.tickComplete();
      var next = branches(user, true, environment(user), 1, 0);
      assertEquals(1, next.size());
      assertFalse(next.get(0).moveConfig().isHandActive());
      assertTrue(next.get(0).isSprinting());
    }
  }

  @Test
  void forcedReleasePreservesCustomOffhandSpeedAndSprintRules() {
    User user = user(ProtocolVersions.VER_26_2);
    var inventory = user.meta().inventory();
    var stack = new ItemStack(MinecraftKey.withDefaultNamespace("stick"), 1, user.protocolVersion());
    stack.setComponents(ItemComponentPatch.EMPTY
      .with(MinecraftKey.withDefaultNamespace("consumable"), ItemComponentValue.fields(Map.of(
        "consume_seconds", ItemComponentValue.of(1.0F))))
      .with(MinecraftKey.withDefaultNamespace("use_effects"), ItemComponentValue.fields(Map.of(
        "can_sprint", ItemComponentValue.of(true), "speed_multiplier", ItemComponentValue.of(0.65F)))));
    inventory.playerInventory().update(user.protocolVersion(), 0, false, Map.of(45, stack), false, null).run();
    assertTrue(inventory.activateHandIfUsable(PlayerHand.OFF_HAND));
    assertNotNull(inventory.resetActiveHand());

    var environment = environment(user);
    var current = branches(user, true, environment, 1, 0);
    assertEquals(1, current.size());
    assertTrue(current.get(0).moveConfig().isHandActive());
    assertTrue(current.get(0).isSprinting());
    assertEquals(0.65F, current.get(0).modifiedImmutableView(environment).itemUseSpeedMultiplier());
  }

  @Test
  void modernInactivePacketStateProducesOnlyInactiveMovement() {
    User user = modernUserWithBow();

    List<MovementSearchBranch> branches = branches(user, false);

    assertEquals(1, branches.size());
    assertFalse(branches.get(0).moveConfig().isHandActive());
  }

  @Test
  void modernConfirmedSlotSwitchCanRestartUseBeforeItsPacketBoundary() {
    User user = user(ProtocolVersions.VER_26_3);
    setHotbarItem(user, 0, "bow");
    setHotbarItem(user, 1, "golden_apple");
    InventoryMetadata inventory = user.meta().inventory();
    inventory.setHeldItemSlot(0);
    user.meta().movement().setLegacyItemUseSlotSwitchPending(true);
    inventory.receiveHeldItemSlot(1);
    MockSimulationEnvironment environment = environment(user);
    environment.setSprinting(true);

    List<MovementSearchBranch> branches = branches(
      user, true, environment, 1, 0
    );

    assertEquals(2, branches.size());
    assertFalse(branches.get(0).moveConfig().isHandActive());
    assertTrue(branches.get(1).moveConfig().isHandActive());
    assertTrue(branches.get(1).moveConfig().isSprinting());
    assertEquals(
      0.2F,
      branches.get(1).modifiedImmutableView(environment)
        .itemUseSpeedMultiplier()
    );

    inventory.tickComplete();
    List<MovementSearchBranch> nextTickBranches = branches(
      user, true, environment, 1, 0
    );
    assertEquals(1, nextTickBranches.size());
    assertFalse(nextTickBranches.get(0).moveConfig().isHandActive());
  }

  @Test
  void modernOrdinarySlotPacketDoesNotInferUnannouncedUse() {
    User user = user(ProtocolVersions.VER_26_3);
    setHotbarItem(user, 0, "bow");
    setHotbarItem(user, 1, "golden_apple");
    InventoryMetadata inventory = user.meta().inventory();
    inventory.setHeldItemSlot(0);
    inventory.receiveHeldItemSlot(1);

    List<MovementSearchBranch> branches = branches(
      user, true, environment(user), 1, 0
    );

    assertEquals(1, branches.size());
    assertFalse(branches.get(0).moveConfig().isHandActive());
  }

  @Test
  void modernHeldSlotPacketKeepsInterruptedUseForOneMovement() {
    User user = modernUserWithBow(ProtocolVersions.VER_1_20_5);
    setHotbarItem(user, 2, "stone");
    InventoryMetadata inventory = user.meta().inventory();
    inventory.activateHandIfUsable(PlayerHand.MAIN_HAND);
    inventory.tickComplete();

    inventory.receiveHeldItemSlot(2);
    MockSimulationEnvironment environment = environment(user);
    List<MovementSearchBranch> switchBranches = branches(
      user, true, environment, 1, 0
    );

    assertEquals(2, switchBranches.size());
    assertFalse(switchBranches.get(0).moveConfig().isHandActive());
    assertTrue(switchBranches.get(1).moveConfig().isHandActive());
    assertEquals(
      0.2F,
      switchBranches.get(1).modifiedImmutableView(environment)
        .itemUseSpeedMultiplier()
    );

    inventory.tickComplete();
    List<MovementSearchBranch> nextTickBranches = branches(
      user, true, environment(user), 1, 0
    );
    assertEquals(1, nextTickBranches.size());
    assertFalse(nextTickBranches.get(0).moveConfig().isHandActive());
  }

  @Test
  void modernActivePacketStateProducesOnlyActiveMovement() {
    User user = modernUserWithBow();
    user.meta().inventory().activateHand();
    SimulationEnvironment environment = environment(user);

    List<MovementSearchBranch> branches = branches(user, false, environment);

    assertEquals(1, branches.size());
    assertTrue(branches.get(0).moveConfig().isHandActive());
    assertEquals(
      0.2F,
      branches.get(0).modifiedImmutableView(environment).itemUseSpeedMultiplier()
    );
  }

  @Test
  void usingTranslatedOffhandShieldAppliesClientSprintAndSlowdownRules() {
    MinecraftVersion previous = MinecraftVersion.current();
    try {
      MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
      User user = user(ProtocolVersions.VER_1_9);
      setHotbarItem(user, 0, "diamond_sword");
      var inventory = user.meta().inventory();
      var shield = new de.jpx3.intave.item.ItemStack(MinecraftKey.withDefaultNamespace("shield"), 1, user.protocolVersion());
      inventory.playerInventory().update(user.protocolVersion(), 0, false, java.util.Map.of(45, shield), false, null).run();
      assertTrue(inventory.activateHandIfUsable(PlayerHand.OFF_HAND));
      var environment = environment(user);
      environment.setSprinting(true);
      var candidates = branches(user, true, environment, 1, 0);
      assertEquals(1, candidates.size());
      assertTrue(candidates.get(0).moveConfig().isHandActive());
      assertFalse(candidates.get(0).moveConfig().isSprinting());
      assertEquals(0.2F, candidates.get(0).modifiedImmutableView(environment).itemUseSpeedMultiplier());
    } finally {
      MinecraftVersion.setCurrent(previous);
    }
  }

  @Test
  void modernEstablishedMainHandUsePermitsOneDelayedSlotSwitchTransition() {
    User user = modernUserWithBow(ProtocolVersions.VER_26_3);
    user.meta().inventory().activateHand();
    user.meta().inventory().tickComplete();
    SimulationEnvironment environment = environment(user);

    List<MovementSearchBranch> branches = branches(user, false, environment, 1, 0);

    assertEquals(2, branches.size());
    assertTrue(branches.get(0).moveConfig().isHandActive());
    assertFalse(branches.get(1).moveConfig().isHandActive());
    assertTrue(
      branches.get(1).modifiedImmutableView(environment)
        .legacyItemUseSlotSwitchPending()
    );
  }

  @Test
  void disabledShieldRetriesAndSlotConfirmationKeepNormalMovement() {
    User user = user(ProtocolVersions.VER_1_21_4);
    InventoryMetadata inventory = user.meta().inventory();
    setHotbarItem(user, 1, "shield");
    inventory.playerInventory().setCooldown(MinecraftKey.withDefaultNamespace("shield"), 2);
    user.meta().movement().setLegacyItemUseSlotSwitchPending(true);
    inventory.receiveHeldItemSlot(1);
    assertFalse(inventory.activateHandIfUsable(PlayerHand.MAIN_HAND));
    var candidates = branches(user, false, environment(user), 1, 0);
    assertEquals(1, candidates.size());
    assertFalse(candidates.get(0).moveConfig().isHandActive());
  }

  @Test
  void modernHeldItemBurstCannotCreateANoSlowMovementBranch() {
    User user = user(ProtocolVersions.VER_26_3);
    setHotbarItem(user, 0, "bow");
    setHotbarItem(user, 1, "golden_apple");
    setHotbarItem(user, 2, "shield");
    setHotbarItem(user, 3, "arrow");
    InventoryMetadata inventory = user.meta().inventory();
    inventory.setHeldItemSlot(0);
    inventory.activateHandIfUsable(PlayerHand.MAIN_HAND);
    inventory.tickComplete();

    inventory.receiveHeldItemSlot(1);
    inventory.receiveHeldItemSlot(2);
    inventory.receiveHeldItemSlot(0);
    inventory.clearItemUseTickTransitions();

    MockSimulationEnvironment environment = environment(user);
    environment.setLegacyItemUseSlotSwitchPending(
      user.meta().movement().legacyItemUseSlotSwitchPending()
    );
    List<MovementSearchBranch> branches = branches(
      user, false, environment, 1, 0
    );

    assertEquals(1, branches.size());
    assertTrue(branches.get(0).moveConfig().isHandActive());
    assertFalse(
      branches.get(0).modifiedImmutableView(environment)
        .legacyItemUseSlotSwitchPending()
    );
  }

  @Test
  void modernOffhandUseDoesNotPermitMainHandSlotSwitchTransition() {
    User user = modernUserWithBow(ProtocolVersions.VER_26_3);
    setOffhandItem(user, "bow");
    user.meta().inventory().activateHandIfUsable(PlayerHand.OFF_HAND);
    user.meta().inventory().tickComplete();

    List<MovementSearchBranch> branches = branches(
      user, false, environment(user), 1, 0
    );

    assertEquals(1, branches.size());
    assertTrue(branches.get(0).moveConfig().isHandActive());
  }

  @Test
  void minecraft19ActiveUseStopsExistingSprintBeforeMovement() {
    User user = modernUserWithBow(ProtocolVersions.VER_1_9);
    user.meta().inventory().activateHand();
    MockSimulationEnvironment environment = environment(user);
    environment.setSprinting(true);

    List<MovementSearchBranch> branches = branches(user, true, environment);

    assertEquals(1, branches.size());
    assertTrue(branches.get(0).moveConfig().isHandActive());
    assertFalse(branches.get(0).moveConfig().isSprinting());
  }

  @Test
  void minecraft114ActiveUsePreservesExistingSprint() {
    User user = modernUserWithBow(ProtocolVersions.VER_1_14);
    user.meta().inventory().activateHand();
    MockSimulationEnvironment environment = environment(user);
    environment.setSprinting(true);

    List<MovementSearchBranch> branches = branches(user, true, environment);

    assertEquals(1, branches.size());
    assertTrue(branches.get(0).moveConfig().isHandActive());
    assertTrue(branches.get(0).moveConfig().isSprinting());
  }

  @Test
  void minecraft1214StopsItemUseSprintAboveWater() {
    User user = modernUserWithBow(ProtocolVersions.VER_1_21_4);
    user.meta().inventory().activateHand();
    MockSimulationEnvironment environment = environment(user);
    environment.setSprinting(true);

    List<MovementSearchBranch> branches = branches(user, true, environment);

    assertEquals(1, branches.size());
    assertFalse(branches.get(0).moveConfig().isSprinting());
  }

  @Test
  void minecraft1214PreservesItemUseSprintUnderwater() {
    User user = modernUserWithBow(ProtocolVersions.VER_1_21_4);
    user.meta().inventory().activateHand();
    MockSimulationEnvironment environment = environment(user);
    environment.setSprinting(true);
    environment.setEyesInWater(true);

    List<MovementSearchBranch> branches = branches(user, true, environment);

    assertEquals(1, branches.size());
    assertTrue(branches.get(0).moveConfig().isSprinting());
  }

  @Test
  void minecraft1215PreservesItemUseSprintAgain() {
    User user = modernUserWithBow(ProtocolVersions.VER_1_21_5);
    user.meta().inventory().activateHand();
    MockSimulationEnvironment environment = environment(user);
    environment.setSprinting(true);

    List<MovementSearchBranch> branches = branches(user, true, environment);

    assertEquals(1, branches.size());
    assertTrue(branches.get(0).moveConfig().isSprinting());
  }

  private static User minecraft18UserWithSwordInSlot(int slot) {
    User user = user(ProtocolVersions.VER_1_8);
    setHotbarItem(user, slot, "diamond_sword");
    user.meta().inventory().setHeldItemSlot(0);
    return user;
  }

  private static User modernUserWithBow() {
    return modernUserWithBow(ProtocolVersions.VER_1_21_11);
  }

  private static User modernUserWithBow(int protocolVersion) {
    User user = user(protocolVersion);
    setHotbarItem(user, 0, "bow");
    setHotbarItem(user, 1, "arrow");
    user.meta().inventory().setHeldItemSlot(0);
    return user;
  }

  private static List<MovementSearchBranch> branches(User user, boolean sprinting) {
    return branches(user, sprinting, environment(user));
  }

  private static List<MovementSearchBranch> branches(
    User user,
    boolean sprinting,
    SimulationEnvironment environment
  ) {
    return branches(user, sprinting, environment, 0, 0);
  }

  private static List<MovementSearchBranch> branches(
    User user,
    boolean sprinting,
    SimulationEnvironment environment,
    int forward,
    int strafe
  ) {
    return branches(user, sprinting, environment, forward, strafe, true);
  }

  private static List<MovementSearchBranch> branches(
    User user,
    boolean sprinting,
    SimulationEnvironment environment,
    int forward,
    int strafe,
    boolean enforceItemSlowdown
  ) {
    MovementSearchInput input = MovementSearchInput.forTick(user, null, environment, enforceItemSlowdown);
    MovementSearchBranch inputBranch = MovementSearchBranch.blank(input)
      .withKeypress(forward, strafe)
      .withSprintingSetTo(sprinting);
    List<MovementSearchBranch> output = new ArrayList<>();
    new UseItemBrancher().branch(input, inputBranch, output);
    return output;
  }

  private static MockSimulationEnvironment environment(User user) {
    MockSimulationEnvironment environment = new MockSimulationEnvironment(user);
    environment.setPose(Pose.STANDING);
    return environment;
  }

  private static User user(int protocolVersion) {
    User user = UserFactory.createTestUserFor(
      FakePlayerFactory.createPlayer((methodName, arguments) ->
        methodName.equals("getLocation")
          ? new Location(null, 0.0D, 64.0D, 0.0D)
          : null
      ),
      protocolVersion
    );
    UserRepository.manuallyRegisterUser(user.player(), user);
    return user;
  }
}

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

package de.jpx3.intave.check.network.protocol;

import de.jpx3.intave.check.combat.killaura.BlockingHeuristic;
import de.jpx3.intave.check.interaction.InteractionTestSupport;
import de.jpx3.intave.check.movement.branch.ItemUsePrediction;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.tracker.player.InventoryTracker;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.RawVector3d;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.function.ThrowingConsumer;

import java.util.Map;

import static de.jpx3.intave.packet.contract.PacketType.Client.ARM_ANIMATION;
import static de.jpx3.intave.packet.contract.PacketType.Client.TRANSACTION_IN;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static de.jpx3.intave.share.PlayerDigAction.DROP_ALL_ITEMS;
import static de.jpx3.intave.share.PlayerDigAction.DROP_ITEM;
import static de.jpx3.intave.share.PlayerDigAction.RELEASE_USE_ITEM;
import static de.jpx3.intave.share.PlayerHand.MAIN_HAND;
import static org.junit.jupiter.api.Assertions.*;

final class LegacyItemScenarios extends LegacyPacketScenarios {
  static DynamicTest item(String setting, ThrowingConsumer<LegacyItemScenarios> test) {
    return scenario(setting, LegacyItemScenarios::new, test);
  }

  private void startUse(String item) {
    equipForUse(item);
    assertFalse(use(item, AIR_USE, null, RawVector3d.ZERO).isCancelled());
    assertTrue(client.meta().inventory().handActive());
    new ItemUsePrediction(client).assertSlowdownRequired();
    finishUseTick();
    assertClean();
  }

  private void finishUseTick() {
    tick();
    var inventory = client.meta().inventory();
    inventory.clearItemUseTickTransitions();
    inventory.tickComplete();
  }

  void unusableItem(String item) {
    equip(item);
    assertFalse(use(item, AIR_USE, null, RawVector3d.ZERO).isCancelled());
    finishUseTick();
    assertFalse(client.meta().inventory().handActive(), "an unusable item must not impose slowdown");
    assertClean();
  }

  private void selectAfterJoin(int index) {
    // Establish a real last slot and finish the join grace period, including for slot zero.
    for (int step = 5; step >= 0; step--) {
      assertFalse(slot((index + step) % 9).isCancelled());
      tick();
    }
    assertClean();
  }

  void repeatedSelection(int index) {
    selectAfterJoin(index);
    slot(index);
    tick();
    assertEquals(1, reports, "repeated selected slot " + index);
  }

  void slotsAcrossRespawn() throws ReflectiveOperationException {
    selectAfterJoin(0);
    requestRespawn(client);
    sendRespawn(client, true);
    slot(0);
    assertEquals(1, reports);
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new MovementDispatcher());
      var sent = sendRespawn(client, false);
      assertFalse(slot(0).isCancelled());
      assertEquals(1, reports, "the first selection after respawn is allowed");
      var reply = NativeFeedbackTestSupport.acknowledgement(client, sent.getLast());
      assertTrue(receive(client, TRANSACTION_IN, reply.packet()).isCancelled());
      assertFalse(slot(0).isCancelled());
      assertEquals(1, reports, "an in-flight slot must not prime the next player");
      slot(0);
      assertEquals(2, reports, "respawn must not restart the join grace period");
    }
  }

  void invalidDirectUse() {
    equipForUse("golden_apple");
    var inventory = client.meta().inventory();
    assertTrue(use("golden_apple", BlockPosition.ORIGIN, null, RawVector3d.ZERO).isCancelled());
    assertEquals(1, reports);
    assertFalse(inventory.handActive());
    assertFalse(use("golden_apple", AIR_USE, null, RawVector3d.ZERO).isCancelled());
    assertTrue(inventory.handActive());
    long sequence = inventory.activeItemUseSequence();
    finishUseTick();
    assertTrue(use("golden_apple", AIR_USE, null, new RawVector3d(0, 0.0625, 0)).isCancelled());
    assertEquals(2, reports);
    assertTrue(inventory.handActive());
    assertEquals(sequence, inventory.activeItemUseSequence());
    assertFalse(inventory.repeatedItemUseRequestThisTick());
  }

  void switchBackDuringUse(String item, boolean emptySlot) {
    startUse(item);
    if (!emptySlot) {
      setHotbarItem(client, 1, "stone");
    }
    var inventory = client.meta().inventory();
    assertFalse(slot(1).isCancelled());
    assertFalse(inventory.handActive(), "an ordinary switch ends use");
    assertClean();
    if (!slot(0).isCancelled()) {
      assertTrue(inventory.handActive());
      assertTrue(inventory.suspiciousNoSlowdownPacketPatternThisTick());
      new ItemUsePrediction(client).assertSlowdownRequired();
    }
  }

  void useSecondSlot(String item) {
    startUse(item);
    setHotbarItem(client, 1, item);
    var inventory = client.meta().inventory();
    long firstUse = inventory.activeItemUseSequence();
    assertFalse(slot(1).isCancelled());
    assertFalse(inventory.handActive());
    assertFalse(use(item, AIR_USE, null, RawVector3d.ZERO).isCancelled());
    assertTrue(inventory.handActive());
    assertNotEquals(firstUse, inventory.activeItemUseSequence());
    new ItemUsePrediction(client).assertSlowdownRequired();
    assertClean();
  }

  void switchBeforeAttack(String item) throws ReflectiveOperationException {
    linker.linkSubscriptionsIn(new InteractionTestSupport().multiActions);
    startUse(item);
    assertFalse(slot(1).isCancelled());
    finishUseTick();
    assertFalse(slot(0).isCancelled());
    assertFalse(client.meta().inventory().handActive());
    assertFalse(receive(client, ARM_ANIMATION).isCancelled());
    assertFalse(attack().isCancelled());
    tick();
    assertClean();
  }

  void repeatedUse(String item, int delayTicks) {
    startUse(item);
    for (int tick = 1; tick < delayTicks; tick++) {
      finishUseTick();
    }
    var inventory = client.meta().inventory();
    assertTrue(inventory.handActive());
    assertClean();
    long original = inventory.activeItemUseSequence();
    var prediction = new ItemUsePrediction(client);
    prediction.selectUnannouncedSwitch();
    if (!use(item, AIR_USE, null, RawVector3d.ZERO).isCancelled()) {
      assertTrue(inventory.repeatedItemUseRequestThisTick());
      assertEquals(original, inventory.activeItemUseSequence());
      prediction.assertSlowdownRequired();
    }
  }

  void uninterruptedUse(String item) {
    startUse(item);
    var prediction = new ItemUsePrediction(client);
    prediction.selectUnannouncedSwitch();
    finishUseTick();
    assertTrue(client.meta().inventory().handActive());
    prediction.assertSlowdownRequired();
    assertClean();
  }

  private void startStack(String item, int amount) throws ReflectiveOperationException {
    equipForUse(item);
    linker.linkSubscriptionsIn(new InteractionTestSupport().multiActions);
    linker.linkSubscriptionsIn(new InventoryTracker());
    var inventory = client.meta().inventory();
    int protocol = client.protocolVersion();
    var stack = new ItemStack(MinecraftKey.withDefaultNamespace(item), amount, protocol);
    inventory.playerInventory().update(protocol, 0, false, Map.of(36, stack), false, null).run();
    assertFalse(useStack(stack, AIR_USE, null, RawVector3d.ZERO).isCancelled());
    assertTrue(inventory.handActive());
    assertClean();
  }

  void dropWhileEating(String item) throws ReflectiveOperationException {
    startStack(item, 2);
    var inventory = client.meta().inventory();
    long sequence = inventory.activeItemUseSequence();
    assertFalse(dig(DROP_ITEM, BlockPosition.ORIGIN, Direction.DOWN).isCancelled());
    assertEquals(1, inventory.playerInventory().interactionItem(MAIN_HAND).amount());
    assertTrue(inventory.handActive(), "one item remains in the active stack");
    assertEquals(sequence, inventory.activeItemUseSequence());
    new ItemUsePrediction(client).assertSlowdownRequired();
    assertClean();
  }

  void dropRemainingItems(boolean entireStack) throws ReflectiveOperationException {
    startStack("golden_apple", 2);
    var inventory = client.meta().inventory();
    finishUseTick();
    if (!entireStack) {
      var prediction = new ItemUsePrediction(client);
      prediction.selectUnannouncedSwitch();
      assertFalse(dig(DROP_ITEM, BlockPosition.ORIGIN, Direction.DOWN).isCancelled());
      prediction.assertSlowdownRequired();
    }
    assertFalse(dig(entireStack ? DROP_ALL_ITEMS : DROP_ITEM, BlockPosition.ORIGIN, Direction.DOWN).isCancelled());
    assertTrue(inventory.isKnownEmpty(MAIN_HAND.equipmentSlot()));
    assertFalse(inventory.handActive(), "emptying the hand ends item use");
    assertClean();
  }

  void releaseBeforeAttack(String item) throws ReflectiveOperationException {
    linker.linkSubscriptionsIn(new InteractionTestSupport().multiActions);
    normalRelease(item);
    assertFalse(receive(client, ARM_ANIMATION).isCancelled());
    assertFalse(attack().isCancelled());
    tick();
    assertClean();
  }

  void invalidRelease(String item, Direction face) {
    normalRelease(item);
    var inventory = client.meta().inventory();
    assertFalse(use(item, AIR_USE, null, RawVector3d.ZERO).isCancelled());
    finishUseTick();
    assertClean();
    assertTrue(inventory.handActive());
    boolean cancelled = dig(RELEASE_USE_ITEM, BlockPosition.ORIGIN, face).isCancelled();
    assertDetected(cancelled, "invalid item release face " + face);
    assertTrue(inventory.handActive(), "spoofed release must not remove slowdown");
    assertTrue(inventory.releaseItemNextTick);
  }

  void useAndReleaseBeforeMovement(String item) throws ReflectiveOperationException {
    linker.linkSubscriptionsIn(new BlockingHeuristic(combatCheck()));
    normalRelease(item);
    boolean cancelled = use(item, AIR_USE, null, RawVector3d.ZERO).isCancelled();
    cancelled |= dig(RELEASE_USE_ITEM, BlockPosition.ORIGIN, Direction.DOWN).isCancelled();
    finishUseTick();
    assertDetected(cancelled, "started and released the same item before movement");
  }

  void missingCarriedStack(String item) {
    normalRelease(item);
    if (!use(null, AIR_USE, null, RawVector3d.ZERO).isCancelled()) {
      assertTrue(client.meta().inventory().handActive(), "server-confirmed equipment determines use");
      new ItemUsePrediction(client).assertSlowdownRequired();
    }
  }

  private void normalRelease(String item) {
    startUse(item);
    assertFalse(dig(RELEASE_USE_ITEM, BlockPosition.ORIGIN, Direction.DOWN).isCancelled());
    assertFalse(client.meta().inventory().handActive());
    finishUseTick();
    assertClean();
  }
}

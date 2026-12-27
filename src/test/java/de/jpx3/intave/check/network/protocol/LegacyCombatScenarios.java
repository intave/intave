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

import de.jpx3.intave.check.combat.Autoclicker;
import de.jpx3.intave.check.combat.autoclicker.ClickSpeedLimiter;
import de.jpx3.intave.check.combat.killaura.BlockingHeuristic;
import de.jpx3.intave.check.combat.killaura.PacketPlayerActionToggleHeuristic;
import de.jpx3.intave.check.interaction.InteractionTestSupport;
import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.PlayerAction;
import de.jpx3.intave.share.RawVector3d;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.function.ThrowingConsumer;

import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static de.jpx3.intave.share.PlayerAction.*;
import static de.jpx3.intave.share.PlayerDigAction.RELEASE_USE_ITEM;
import static org.junit.jupiter.api.Assertions.*;

final class LegacyCombatScenarios extends LegacyPacketScenarios {
  enum BetweenUses { NOTHING, ATTACK, SWITCH_SLOTS }

  static DynamicTest combat(String setting, ThrowingConsumer<LegacyCombatScenarios> test) {
    return scenario(setting, LegacyCombatScenarios::new, test);
  }

  void attackWithoutSwing() throws ReflectiveOperationException {
    linkSwingChecks();
    receive(client, ARM_ANIMATION);
    assertFalse(attack().isCancelled());
    tick();
    assertClean();

    boolean cancelled = attack().isCancelled();
    tick();
    assertDetected(cancelled, "attack without a swing in this tick");
  }

  void withinClickLimit(int limit, int attacksPerSecond) throws ReflectiveOperationException {
    linker.linkSubscriptionsIn(new ClickSpeedLimiter(enabledCheck(Autoclicker.class), limit));
    assertFalse(attackForOneSecond(attacksPerSecond), "attacks within the configured limit are allowed");
    assertClean();
  }

  void overClickLimit(int limit, int attacksPerSecond) throws ReflectiveOperationException {
    withinClickLimit(limit, limit);
    assertDetected(attackForOneSecond(attacksPerSecond), attacksPerSecond + " attacks in twenty ticks");
  }

  private boolean attackForOneSecond(int attacksPerSecond) {
    int sent = 0;
    boolean cancelled = false;
    for (int tick = 1; tick <= 20; tick++) {
      while (sent < tick * attacksPerSecond / 20) {
        receive(client, ARM_ANIMATION);
        cancelled |= attack().isCancelled();
        sent++;
      }
      tick();
    }
    return cancelled;
  }

  void attackDuringUse(String item) throws ReflectiveOperationException {
    equipForUse(item);
    linker.linkSubscriptionsIn(new InteractionTestSupport().multiActions);
    receive(client, ARM_ANIMATION);
    assertFalse(attack().isCancelled());
    assertFalse(use(item, AIR_USE, null, RawVector3d.ZERO).isCancelled());
    tick();
    assertTrue(client.meta().inventory().handActive());
    assertClean();

    receive(client, ARM_ANIMATION);
    assertDetected(attack().isCancelled(), "an attack during uninterrupted use of " + item);
  }

  void releaseAndReuse(String item, BetweenUses between) throws ReflectiveOperationException {
    linker.linkSubscriptionsIn(new BlockingHeuristic(combatCheck()));
    setHotbarItem(client, 0, item);
    assertFalse(use(item, AIR_USE, null, RawVector3d.ZERO).isCancelled());
    tick();
    assertFalse(dig(RELEASE_USE_ITEM, BlockPosition.ORIGIN, Direction.DOWN).isCancelled());
    tick();
    assertFalse(use(item, AIR_USE, null, RawVector3d.ZERO).isCancelled());
    tick();
    assertClean();

    boolean cancelled = dig(RELEASE_USE_ITEM, BlockPosition.ORIGIN, Direction.DOWN).isCancelled();
    if (between == BetweenUses.SWITCH_SLOTS) {
      cancelled |= slot(1).isCancelled();
      cancelled |= slot(0).isCancelled();
    }
    if (between == BetweenUses.ATTACK) {
      receive(client, ARM_ANIMATION);
      cancelled |= attack().isCancelled();
    }
    cancelled |= use(item, AIR_USE, null, RawVector3d.ZERO).isCancelled();
    tick();
    assertDetected(cancelled, "release and reuse before movement");
  }

  void multipleSlotSwitches() throws ReflectiveOperationException {
    linker.linkSubscriptionsIn(new BlockingHeuristic(combatCheck()));
    setHotbarItem(client, 0, "diamond_sword");
    assertFalse(slot(1).isCancelled());
    assertFalse(slot(0).isCancelled());
    assertFalse(use("diamond_sword", AIR_USE, null, RawVector3d.ZERO).isCancelled());
    tick();
    assertClean();

    boolean cancelled = dig(RELEASE_USE_ITEM, BlockPosition.ORIGIN, Direction.DOWN).isCancelled();
    cancelled |= slot(1).isCancelled();
    cancelled |= slot(0).isCancelled();
    cancelled |= slot(1).isCancelled();
    cancelled |= slot(0).isCancelled();
    tick();
    assertDetected(cancelled, "two complete hotbar round trips in one tick");
  }

  private void linkActions() throws ReflectiveOperationException {
    linker.linkSubscriptionsIn(new PacketPlayerActionToggleHeuristic(combatCheck()));
    linkPlayerActions();
  }

  void actionsAcrossRespawn() throws ReflectiveOperationException {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new MovementDispatcher());
      var sent = sendRespawn(client, false);
      // The old player was still alive during a dimension change.
      assertFalse(action(START_SPRINTING));
      assertFalse(action(PRESS_SHIFT_KEY));
      var movement = client.meta().movement();
      assertTrue(movement.sprinting && movement.sneaking);
      var reply = NativeFeedbackTestSupport.acknowledgement(client, sent.getLast());
      assertTrue(receive(client, TRANSACTION_IN, reply.packet()).isCancelled());
      assertFalse(movement.sprinting);
      assertFalse(movement.sneaking);
      assertFalse(action(START_SPRINTING));
      assertFalse(action(PRESS_SHIFT_KEY));
      assertClean();
      assertTrue(action(STOP_SPRINTING));
      assertTrue(action(RELEASE_SHIFT_KEY));
      assertEquals(2, reports);
    }
  }

  void actionSequence(PlayerAction... actions) throws ReflectiveOperationException {
    linkActions();
    boolean sneak = actions[0].isSneakRelated();
    PlayerAction start = sneak ? PRESS_SHIFT_KEY : START_SPRINTING;
    PlayerAction stop = sneak ? RELEASE_SHIFT_KEY : STOP_SPRINTING;
    assertFalse(action(start));
    tick();
    assertFalse(action(stop));
    tick();
    if (actions[0] == stop) {
      assertFalse(action(start));
      tick();
    }
    if (!sneak) {
      receive(client, ARM_ANIMATION);
      assertFalse(attack().isCancelled());
    }
    assertClean();

    boolean cancelled = false;
    for (PlayerAction action : actions) {
      cancelled |= action(action);
    }
    tick();
    assertDetected(cancelled, "multiple transitions of one control between movements");
  }

  void repeatedAction(PlayerAction action) throws ReflectiveOperationException {
    linkActions();
    if (action == RELEASE_SHIFT_KEY) {
      assertFalse(action(PRESS_SHIFT_KEY));
      tick();
    }
    assertFalse(action(action));
    tick();
    assertClean();

    boolean cancelled = false;
    for (int repeat = 0; repeat < 3; repeat++) {
      if (action == START_SPRINTING) {
        receive(client, ARM_ANIMATION);
        assertFalse(attack().isCancelled());
      }
      cancelled |= action(action);
      tick();
    }
    assertDetected(cancelled, "repeated " + action + " without a matching opposite transition");
  }

  private boolean action(PlayerAction action) {
    return playerAction(client, action).isCancelled();
  }
}

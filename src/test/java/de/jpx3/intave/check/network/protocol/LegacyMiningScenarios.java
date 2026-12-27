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

import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.mining.MiningSpeed;
import de.jpx3.intave.check.combat.killaura.CivbreakHeuristic;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.check.interaction.interaction.CompletionDurationCheck;
import de.jpx3.intave.check.interaction.interaction.RestartCheck;
import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.tracker.block.BlockUpdateTracker;
import de.jpx3.intave.player.effect.Effect;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.MinecraftKey;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.function.ThrowingConsumer;

import java.util.function.LongSupplier;

import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static de.jpx3.intave.share.PlayerDigAction.*;
import static org.junit.jupiter.api.Assertions.*;

final class LegacyMiningScenarios extends LegacyPacketScenarios {
  enum Conditions {
    GROUNDED(true, false, 6),
    AIRBORNE(false, false, 29),
    FATIGUED(true, true, 19),
    AIRBORNE_FATIGUED(false, true, 94);

    final boolean grounded;
    final boolean fatigued;
    final int normalTicks;

    Conditions(boolean grounded, boolean fatigued, int normalTicks) {
      this.grounded = grounded;
      this.fatigued = fatigued;
      this.normalTicks = normalTicks;
    }
  }

  private static final BlockPosition TARGET = new BlockPosition(0, 63, 1);
  private long nowMillis = 10_000;

  static DynamicTest mining(String setting, ThrowingConsumer<LegacyMiningScenarios> test) {
    return scenario(setting, LegacyMiningScenarios::new, session -> {
      session.linkMining();
      test.accept(session);
    });
  }

  @Override
  BlockCache worldBlocks() {
    return STONE_FLOOR;
  }

  private void linkMining() throws ReflectiveOperationException {
    var parent = enabledCheck(Interaction.class);
    var completion = new CompletionDurationCheck(parent);
    field(CompletionDurationCheck.class, "millis").set(completion, (LongSupplier) () -> nowMillis);
    linker.linkSubscriptionsIn(new BlockUpdateTracker());
    linker.linkSubscriptionsIn(completion);
    linker.linkSubscriptionsIn(new RestartCheck(parent, completion));
    linker.linkSubscriptionsIn(new CivbreakHeuristic(combatCheck()));
    setHotbarItem(client, 0, "diamond_pickaxe");
    client.meta().movement().setOnGround(true);
    advance(8);
  }

  private void advance(int count) {
    for (int tick = 0; tick < count; tick++) {
      var movement = client.meta().movement();
      assertFalse(move(FLYING, movement.position(), movement.onGround()).isCancelled());
      nowMillis += 50;
    }
  }

  private boolean mine(BlockPosition target, int damageTicks) {
    if (dig(START_DESTROY_BLOCK, target, Direction.UP).isCancelled()) {
      return true;
    }
    // A legacy client sends the stop before the movement packet on its last damage tick.
    advance(damageTicks - 1);
    return dig(STOP_DESTROY_BLOCK, target, Direction.UP).isCancelled();
  }

  private void normalBreak(int expectedTicks) {
    float damage = MiningSpeed.damage(client, TARGET);
    assertTrue(damage > 0 && damage * expectedTicks >= 1 && damage * (expectedTicks - 1) < 1,
      () -> "Unexpected damage per tick " + damage);
    assertFalse(mine(TARGET, expectedTicks));
    advance(6);
    assertFalse(mine(TARGET, expectedTicks));
    assertClean();
  }

  private void applyConditions(Conditions conditions) {
    client.meta().movement().setOnGround(conditions.grounded);
    if (conditions.fatigued) {
      client.meta().abilities().potions().put(MinecraftKey.withDefaultNamespace("mining_fatigue"), new Effect(0, 500, false, 0));
    }
  }

  void breakWithProgressFloor(Conditions conditions, float minimumProgress) {
    applyConditions(conditions);
    normalBreak(conditions.normalTicks);
    float damage = MiningSpeed.damage(client, TARGET);
    // The controller already applied one damage tick before the first progress adjustment.
    float progress = Math.max(damage, minimumProgress);
    for (int tick = 2; tick <= conditions.normalTicks; tick++) {
      progress += damage;
      if (progress >= 1) {
        assertBreakTiming(tick, conditions.normalTicks);
        return;
      }
    }
    fail("Progress did not reach the vanilla threshold");
  }

  void breakAtThreshold(Conditions conditions, float threshold) {
    applyConditions(conditions);
    normalBreak(conditions.normalTicks);
    float damage = MiningSpeed.damage(client, TARGET);
    float progress = 0;
    for (int tick = 1; tick <= conditions.normalTicks; tick++) {
      progress += damage;
      if (progress >= threshold || tick * damage >= threshold) {
        // START occupied its own tick before the first damage update.
        assertBreakTiming(tick + 1, conditions.normalTicks);
        return;
      }
    }
    fail("Progress did not reach the configured threshold");
  }

  private void assertBreakTiming(int damageTicks, int expectedTicks) {
    if (damageTicks < expectedTicks) {
      assertEarlyBreakRejected(damageTicks, expectedTicks);
    } else {
      advance(6);
      assertFalse(mine(TARGET, damageTicks), "a stop at or after the vanilla completion tick");
      assertClean();
    }
  }

  void acceleratedBreak(int damageTicks, Conditions conditions) {
    applyConditions(conditions);
    normalBreak(conditions.normalTicks);
    assertEarlyBreakRejected(damageTicks, conditions.normalTicks);
  }

  private void assertEarlyBreakRejected(int damageTicks, int expectedTicks) {
    assertTrue(damageTicks > 0 && damageTicks < expectedTicks);
    for (int round = 0; round < 8; round++) {
      advance(6);
      if (mine(TARGET, damageTicks) || reports > 0) {
        return;
      }
    }
    fail("Repeated " + damageTicks + "-tick breaks accepted for a " + expectedTicks + "-tick block");
  }

  void shortenedCooldown(int delay) {
    normalBreak(6);
    assertTrue(delay >= 0 && delay < 5);
    // Keep every individual break legal. Only the interval between breaks changes.
    for (int round = 0; round < 24; round++) {
      advance(1 + delay);
      if (mine(TARGET, 6) || reports > 0) {
        return;
      }
    }
    fail("Repeated mining accepted with a " + delay + "-tick restart delay");
  }

  void normalCooldown() {
    normalBreak(6);
  }

  void finishWithFasterTool(int ticks) {
    equip("diamond_pickaxe");
    normalBreak(6);
    float pickaxeDamage = MiningSpeed.damage(client, TARGET);
    for (int round = 0; round < 8; round++) {
      advance(6);
      assertFalse(slot(1).isCancelled());
      assertTrue(MiningSpeed.damage(client, TARGET) * ticks + pickaxeDamage < 1);
      assertFalse(dig(START_DESTROY_BLOCK, TARGET, Direction.UP).isCancelled());
      advance(ticks);
      assertFalse(slot(0).isCancelled());
      assertEquals(pickaxeDamage, MiningSpeed.damage(client, TARGET));
      assertClean();
      if (dig(STOP_DESTROY_BLOCK, TARGET, Direction.UP).isCancelled() || reports > 0) {
        return;
      }
    }
    fail("A last-tick tool change credited the pickaxe for the whole break");
  }

  void miningAcrossRespawn() {
    assertFalse(dig(START_DESTROY_BLOCK, TARGET, Direction.UP).isCancelled());
    advance(5);
    requestRespawn(client);
    sendRespawn(client, true);
    assertFalse(dig(STOP_DESTROY_BLOCK, TARGET, Direction.UP).isCancelled());
    advance(6);
    assertFalse(dig(START_DESTROY_BLOCK, TARGET, Direction.UP).isCancelled());
    sendRespawn(client, false);
    assertTrue(dig(STOP_DESTROY_BLOCK, TARGET, Direction.UP).isCancelled());
    assertClean();
    acceleratedBreak(5, Conditions.GROUNDED);
  }

  void miningDuringRespawn() throws ReflectiveOperationException {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new MovementDispatcher());
      var sent = sendRespawn(client, false);
      assertFalse(dig(START_DESTROY_BLOCK, TARGET, Direction.UP).isCancelled());
      var reply = NativeFeedbackTestSupport.acknowledgement(client, sent.getLast());
      assertTrue(receive(client, TRANSACTION_IN, reply.packet()).isCancelled());
      assertTrue(dig(STOP_DESTROY_BLOCK, TARGET, Direction.UP).isCancelled());
      assertClean();
    }
  }

  void stopWithoutStart(BlockPosition target, Direction face) {
    normalBreak(6);
    advance(6);
    assertDetected(dig(STOP_DESTROY_BLOCK, target, face).isCancelled(), "a mining stop without an active break");
  }

  void distantStarts(boolean duringAttack) {
    normalBreak(6);
    advance(6);
    if (duringAttack) {
      receive(client, ARM_ANIMATION);
      assertFalse(attack().isCancelled());
    }
    assertClean();
    for (int index = 0; index < 2; index++) {
      assertTrue(dig(START_DESTROY_BLOCK, BlockPosition.ORIGIN, Direction.UP).isCancelled(),
        "mining a target outside the player's reach");
    }
    if (!duringAttack) {
      receive(client, ARM_ANIMATION);
    }
    advance(1);
  }
}

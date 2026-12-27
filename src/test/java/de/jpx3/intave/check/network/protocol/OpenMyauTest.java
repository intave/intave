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

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.List;

import static de.jpx3.intave.check.network.protocol.LegacyBlockScenarios.block;
import static de.jpx3.intave.check.network.protocol.LegacyCombatScenarios.combat;
import static de.jpx3.intave.check.network.protocol.LegacyFeedbackScenarios.feedback;
import static de.jpx3.intave.check.network.protocol.LegacyInventoryScenarios.inventory;
import static de.jpx3.intave.check.network.protocol.LegacyItemScenarios.item;
import static de.jpx3.intave.check.network.protocol.LegacyMiningScenarios.mining;
import static de.jpx3.intave.check.network.protocol.LegacyMovementScenarios.movement;
import static de.jpx3.intave.check.network.protocol.LegacyReachScenarios.reach;
import static de.jpx3.intave.check.network.protocol.LegacyTimingScenarios.timing;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.share.PlayerAction.START_SPRINTING;
import static de.jpx3.intave.share.PlayerAction.STOP_SPRINTING;
import static de.jpx3.intave.share.WindowClickType.*;

// OpenMyau 5ee5240, Minecraft 1.8.9 (protocol 47). FloatSlider steps in tenths.
// Chance, target filters and activation delays share tests when the packets are identical.
final class OpenMyauTest {
  @TestFactory
  List<DynamicTest> attackGeometry() {
    var tests = new ArrayList<DynamicTest>();
    tests.add(reach("Reach / KillAura attack range 3.0", LegacyReachScenarios::atReachLimit));
    for (int step = 31; step <= 60; step++) {
      double range = step / 10.0;
      tests.add(reach("Reach / KillAura attack range " + range, c -> c.extendedReach(range)));
    }
    tests.add(reach("KillAura through walls", LegacyReachScenarios::throughSolidBlock));
    tests.add(reach("KillAura rotations off, in range but outside aim", c -> c.outsideHitbox(0.5, false)));
    // HitBox scales the vanilla player's pick border, not the width of the player.
    for (int step = 11; step <= 50; step++) {
      double multiplier = step / 10.0;
      double extra = 0.1 * (multiplier - 1);
      tests.add(reach("HitBox " + multiplier + "x horizontal", c -> c.outsideHitbox(extra, false)));
      tests.add(reach("HitBox " + multiplier + "x vertical", c -> c.outsideHitbox(extra, true)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> projectileAttacks() {
    var tests = new ArrayList<DynamicTest>();
    // Both swing settings send an animation. Disabling rotations can leave the ray off target.
    tests.add(reach("AntiFireball range 3.0", LegacyReachScenarios::fireballPickMargin));
    tests.add(reach("AntiFireball rotations off", LegacyReachScenarios::missedFireball));
    tests.add(reach("AntiFireball approaching and receding targets", LegacyReachScenarios::movingFireball));
    for (int step = 31; step <= 80; step++) {
      double range = step / 10.0;
      tests.add(reach("AntiFireball range " + range, c -> c.distantFireball(range)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> clickRateControls() {
    var tests = new ArrayList<DynamicTest>();
    // Both modules cap the setting at 20. A legal rate alone cannot distinguish automation.
    for (int rate = 1; rate <= 20; rate++) {
      int clicks = rate;
      tests.add(combat("AutoClicker / KillAura " + clicks + " attacks per second", c -> c.withinClickLimit(20, clicks)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> playerActions() {
    return List.of(
      combat("MoreKB LESS_PACKET while already sprinting", c -> c.repeatedAction(START_SPRINTING)),
      combat("MoreKB PACKET", c -> c.actionSequence(STOP_SPRINTING, START_SPRINTING)),
      combat("MoreKB DOUBLE_PACKET", c -> c.actionSequence(STOP_SPRINTING, START_SPRINTING, STOP_SPRINTING, START_SPRINTING)),
      inventory("KillAura inventory check off", LegacyInventoryScenarios::attackWhileOpen),
      inventory("KillAura after closing the inventory", LegacyInventoryScenarios::attackAfterInventoryClose)
    );
  }

  @TestFactory
  List<DynamicTest> itemUse() {
    var tests = new ArrayList<DynamicTest>();
    for (String sword : List.of("wooden_sword", "stone_sword", "iron_sword", "diamond_sword", "golden_sword")) {
      tests.add(combat("KillAura VANILLA attack while blocking with " + sword, c -> c.attackDuringUse(sword)));
      tests.add(item("KillAura SPOOF / HYPIXEL empty slot and back to " + sword, c -> c.switchBackDuringUse(sword, true)));
      tests.add(item("KillAura HYPIXEL occupied slot and back to " + sword, c -> c.switchBackDuringUse(sword, false)));
      tests.add(item("KillAura SWAP block with a second " + sword, c -> c.useSecondSlot(sword)));
      tests.add(item("KillAura INTERACT switch off " + sword + " for a tick", c -> c.switchBeforeAttack(sword)));
      tests.add(item("KillAura BLINK / LEGIT release " + sword + " a tick before attacking", c -> c.releaseBeforeAttack(sword)));
      tests.add(item("NoSlow VANILLA " + sword, c -> c.uninterruptedUse(sword)));
    }
    // Motion and sprint options do not release the active hand.
    for (String stack : List.of("apple", "golden_apple", "potion", "milk_bucket", "bow")) {
      tests.add(item("NoSlow VANILLA / FLOAT " + stack, c -> c.uninterruptedUse(stack)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> inventoryWalk() {
    var tests = new ArrayList<DynamicTest>();
    for (int forward : List.of(-1, 0, 1)) {
      for (int strafe : List.of(-1, 0, 1)) {
        if (forward != 0 || strafe != 0) {
          tests.add(inventory("InvWalk VANILLA forward " + forward + " strafe " + strafe,
            c -> c.movingClick(forward, strafe, false)));
        }
      }
    }
    // A queued click after the player stops is legal. Require evidence of continued movement.
    for (var type : List.of(PICKUP, QUICK_MOVE, SWAP, THROW)) {
      tests.add(inventory("InvWalk LEGIT / HYPIXEL / LEGIT+ queued " + type, c -> c.deferredClick(type)));
    }
    tests.add(inventory("InvWalk / ChestStealer moving during transfer", LegacyInventoryScenarios::movingChestClick));
    tests.add(inventory("ChestStealer zero delay adjacent shift-clicks", c -> c.rapidTransfers(20, true)));
    return tests;
  }

  @TestFactory
  List<DynamicTest> delayedInventory() {
    var tests = new ArrayList<DynamicTest>();
    for (int setting = 0; setting <= 20; setting++) {
      int waitingTicks = setting + 1;
      tests.add(inventory("InvWalk LEGIT+ open delay " + setting, c -> c.deferredClick(QUICK_MOVE, waitingTicks)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> fallingPackets() {
    return List.of(
      movement("NoFall PACKET airborne ground-only update", LegacyMovementScenarios::airborneGroundOnlyPacket),
      movement("AntiVoid BLINK minimum drop", c -> c.suddenDrop(10)),
      movement("AntiVoid BLINK intermediate drop", c -> c.suddenDrop(15)),
      movement("AntiVoid BLINK near maximum drop", c -> c.suddenDrop(19.99))
    );
  }

  @TestFactory
  List<DynamicTest> groundFlags() {
    var tests = new ArrayList<DynamicTest>();
    for (var layout : List.of(FLYING, LOOK, POSITION, POSITION_LOOK)) {
      tests.add(movement("NoFall NO_GROUND on supported ground " + layout, c -> c.groundFlag(layout, true, 0)));
      tests.add(movement("NoFall SPOOF / BLINK mid-fall " + layout, c -> c.groundFlag(layout, false, 4)));
    }
    for (var layout : List.of(POSITION, POSITION_LOOK)) {
      tests.add(movement("NoFall NO_GROUND landing " + layout, c -> c.landing(layout)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> timingAndFeedback() {
    var tests = new ArrayList<DynamicTest>();
    tests.add(feedback("Blink sustained feedback outage", LegacyFeedbackScenarios::stalledConfirmation));
    for (int tick = 1; tick <= 20; tick++) {
      int delay = tick;
      tests.add(feedback("Velocity DELAY " + delay + " ticks", c -> c.delayedKnockback(delay)));
      // LagRange rounds the delay to movement ticks. Include the update that ends the wait.
      tests.add(timing("LagRange attack after " + delay * 50 + " ms", c -> c.delayedApproaches(delay + 1)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> miningProgress() {
    var tests = new ArrayList<DynamicTest>();
    tests.add(mining("SpeedMine delay 4 preserves the five-tick cooldown", LegacyMiningScenarios::normalCooldown));
    for (int setting = 0; setting < 4; setting++) {
      int delay = setting + 1;
      tests.add(mining("SpeedMine delay " + setting, c -> c.shortenedCooldown(delay)));
    }
    // At 0–100% speed the diamond pickaxe reaches the threshold in four to six damage ticks.
    for (int ticks : List.of(4, 5, 6)) {
      tests.add(mining("BedNuker SWAP after " + ticks + " ticks", c -> c.finishWithFasterTool(ticks)));
    }
    // Both modules can mine stone. BedNuker selects a surrounding block on an enclosed bed.
    for (var conditions : LegacyMiningScenarios.Conditions.values()) {
      for (int percent = 0; percent <= 100; percent++) {
        float progress = 0.3F * (percent / 100.0F);
        String setting = percent + "% " + conditions;
        tests.add(mining("SpeedMine progress floor " + setting, c -> c.breakWithProgressFloor(conditions, progress)));
        tests.add(mining("BedNuker surrounding block " + setting, c -> c.breakAtThreshold(conditions, 1 - progress)));
      }
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> placementReach() {
    var tests = new ArrayList<DynamicTest>();
    for (int step = 46; step <= 60; step++) {
      double range = step / 10.0;
      tests.add(block("AutoBlockIn range " + range, c -> c.placementReach(range)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> scaffold() {
    var tests = new ArrayList<DynamicTest>();
    for (int count : List.of(2, 3, 4)) {
      tests.add(block("Scaffold multi-place " + count + " different support faces", c -> c.chainedPlacements(count)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> bedMining() {
    var tests = new ArrayList<DynamicTest>();
    tests.add(block("BedNuker surroundings off through stone", c -> c.bedMining(3.0, true)));
    // The range slider limits distance to the block center. Its near face is half a block closer.
    for (int step = 51; step <= 60; step++) {
      double range = step / 10.0;
      tests.add(block("BedNuker range " + range, c -> c.bedMining(range - 0.55, false)));
    }
    return tests;
  }
}

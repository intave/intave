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
import static de.jpx3.intave.check.network.protocol.LegacyReachScenarios.reach;
import static de.jpx3.intave.check.network.protocol.LegacyTimingScenarios.timing;
import static de.jpx3.intave.packet.contract.PacketType.Client.POSITION;
import static de.jpx3.intave.packet.contract.PacketType.Client.POSITION_LOOK;
import static de.jpx3.intave.share.WindowClickType.*;

// Skid-Technology/OpenSlinky at 4188929b, Minecraft 1.8.9 (protocol 47).
// src/logic defines the packet sequences and src/data/data.s supplies the slider ranges.
final class OpenSlinkyTest {
  @TestFactory
  List<DynamicTest> serverReplies() {
    return List.of(
      feedback("Ping Fix drops keep-alives while transactions continue", LegacyFeedbackScenarios::unansweredKeepAlives),
      feedback("Blink inbound during a sustained feedback outage", LegacyFeedbackScenarios::stalledConfirmation),
      reach("Backtrack attack after the target move is confirmed", LegacyReachScenarios::staleTarget)
    );
  }

  @TestFactory
  List<DynamicTest> knockbackFeedback() {
    var tests = new ArrayList<DynamicTest>();
    for (int ticks = 0; ticks <= 20; ticks++) {
      int delay = ticks;
      tests.add(feedback("Knockback Delay " + delay + " movement ticks between replies", c -> c.delayedKnockback(delay)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> noItemRelease() {
    var tests = new ArrayList<DynamicTest>();
    // Bows and fishing rods are exempt from the release filter.
    tests.add(item("No Item Release bow exemption", c -> c.releaseBeforeAttack("bow")));
    for (String stack : List.of("wooden_sword", "stone_sword", "iron_sword", "diamond_sword", "golden_sword",
      "apple", "golden_apple", "potion", "milk_bucket")) {
      String name = "No Item Release " + stack;
      tests.add(item("Release " + stack + " before attack", c -> c.releaseBeforeAttack(stack)));
      tests.add(combat(name + " then attack", c -> c.attackDuringUse(stack)));
      tests.add(block(name + " then start mining", c -> c.mineDuringUse(stack)));
      tests.add(item(name + " then use again", c -> c.repeatedUse(stack, 1)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> itemUse() {
    var tests = new ArrayList<DynamicTest>();
    tests.add(block("Item Use Fix place while mining", LegacyBlockScenarios::placeWhileMining));
    for (String stack : List.of("diamond_sword", "bow", "apple", "golden_apple", "potion", "milk_bucket")) {
      tests.add(item("No Slow uninterrupted " + stack, c -> c.uninterruptedUse(stack)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> inventoryClicks() {
    var tests = new ArrayList<DynamicTest>();
    // Silent mode sends OPEN_INVENTORY before replaying its queue. Only the movement
    // still visible at the click, or a close in the opening tick, is evidence here.
    for (var type : List.of(PICKUP, QUICK_MOVE, SWAP)) {
      tests.add(inventory("Inv Walk Silent / Inv Manager moving " + type, c -> c.deferredClick(type)));
    }
    tests.add(inventory("Inv Walk Silent open, click and close before movement", LegacyInventoryScenarios::instantClose));
    tests.add(inventory("Inv Walk moving in a chest", LegacyInventoryScenarios::movingChestClick));
    for (int forward : List.of(-1, 0, 1)) {
      for (int strafe : List.of(-1, 0, 1)) {
        if (forward == 0 && strafe == 0) {
          continue;
        }
        String keys = " forward " + forward + " strafe " + strafe;
        tests.add(inventory("Inv Walk Vanilla" + keys, c -> c.movingClick(forward, strafe, false)));
      }
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> clickRates() {
    var tests = new ArrayList<DynamicTest>();
    // Count attacks actually sent in twenty ticks, independent of the click pattern.
    for (int attacks : List.of(21, 22)) {
      tests.add(combat("Auto Clicker " + attacks + " attacks", c -> c.overClickLimit(20, attacks)));
    }
    // Chest Stealer scans slots in order and schedules the next shift-click after 50 ms / speed.
    for (int tenths = 10; tenths <= 40; tenths++) {
      int clicks = tenths * 2;
      tests.add(inventory("Chest Stealer speed " + tenths / 10.0, c -> c.rapidTransfers(clicks, true)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> movementTiming() {
    var tests = new ArrayList<DynamicTest>();
    for (int percent = 101; percent <= 200; percent++) {
      int rate = percent;
      tests.add(timing("Timer speed " + rate + "%", c -> c.acceleratedClock(rate)));
    }
    // Timer Range can issue movement before the freeze or catch up after it.
    for (var layout : List.of(POSITION, POSITION_LOOK)) {
      tests.add(timing("Timer Range burst before freeze vs catch-up " + layout, c -> c.extraTick(layout)));
      for (int delay : List.of(50, 150, 300)) {
        tests.add(timing("Criticals packet catch-up " + layout + " " + delay + " ms", c -> c.delayedLanding(layout, delay)));
      }
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> combatTiming() {
    var tests = new ArrayList<DynamicTest>();
    for (int ticks : List.of(2, 3, 4)) {
      tests.add(timing("Lag Range / Blink flush on attack " + ticks + " steps", c -> c.delayedApproaches(ticks)));
    }
    for (int ticks = 1; ticks <= 20; ticks++) {
      int delay = ticks;
      tests.add(timing("Fake Lag outbound after attack " + delay * 50 + " ms", c -> c.combatPauses(delay)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> fastMine() {
    var tests = new ArrayList<DynamicTest>();
    for (int delay = 0; delay < 5; delay++) {
      int ticks = delay;
      tests.add(mining("Fast Mine break delay " + ticks, c -> c.shortenedCooldown(ticks)));
    }
    // Up to 2x speed. Settings with the same rounded damage duration have identical packets.
    for (var conditions : LegacyMiningScenarios.Conditions.values()) {
      for (int duration = (conditions.normalTicks + 1) / 2; duration < conditions.normalTicks; duration++) {
        int ticks = duration;
        tests.add(mining("Fast Mine " + conditions + " " + ticks + " of " + conditions.normalTicks + " ticks",
          c -> c.acceleratedBreak(ticks, conditions)));
      }
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> attackGeometry() {
    var tests = new ArrayList<DynamicTest>();
    tests.add(reach("Reach distance 3.0", LegacyReachScenarios::atReachLimit));
    for (int step = 301; step <= 600; step++) {
      double distance = step / 100.0;
      tests.add(reach("Reach distance " + distance, c -> c.extendedReach(distance)));
    }
    for (int step = 1; step <= 100; step++) {
      double expansion = step / 100.0;
      tests.add(reach("Hitboxes expand " + expansion + " horizontal miss", c -> c.outsideHitbox(expansion, false)));
      tests.add(reach("Hitboxes expand " + expansion + " vertical miss", c -> c.outsideHitbox(expansion, true)));
    }
    tests.add(reach("Piercing through solid blocks", LegacyReachScenarios::throughSolidBlock));
    return tests;
  }
}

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

import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import org.bukkit.Material;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.List;

import static de.jpx3.intave.check.network.protocol.LegacyBlockScenarios.block;
import static de.jpx3.intave.check.network.protocol.LegacyCombatScenarios.BetweenUses.*;
import static de.jpx3.intave.check.network.protocol.LegacyCombatScenarios.combat;
import static de.jpx3.intave.check.network.protocol.LegacyFeedbackScenarios.feedback;
import static de.jpx3.intave.check.network.protocol.LegacyInventoryScenarios.inventory;
import static de.jpx3.intave.check.network.protocol.LegacyItemScenarios.item;
import static de.jpx3.intave.check.network.protocol.LegacyMiningScenarios.mining;
import static de.jpx3.intave.check.network.protocol.LegacyMovementScenarios.movement;
import static de.jpx3.intave.check.network.protocol.LegacyPacketScenarios.AIR_USE;
import static de.jpx3.intave.check.network.protocol.LegacyReachScenarios.reach;
import static de.jpx3.intave.check.network.protocol.LegacyTimingScenarios.timing;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.share.PlayerAction.*;
import static de.jpx3.intave.share.WindowClickType.*;

// OpenAugustus working tree based on f43b117, Minecraft 1.8.9 (protocol 47).
// Map settings to observable behavior here. A new client can use the same scenarios in its own test class.
// Local triggers and probabilities that produce the same packets share a case.
final class OpenAugustusTest {
  @TestFactory
  List<DynamicTest> combatPackets() {
    return List.of(
      combat("KillAura / TPAura NoSwing, Disabler cancel animation", LegacyCombatScenarios::attackWithoutSwing),
      combat("KillAura Constant / Constant2 / OldHypixel while blocking", c -> c.attackDuringUse("diamond_sword")),
      combat("Disabler cancel release while eating", c -> c.attackDuringUse("golden_apple")),
      combat("Disabler cancel release while drinking", c -> c.attackDuringUse("potion")),
      combat("Disabler cancel release while drawing a bow", c -> c.attackDuringUse("bow")),
      combat("KillAura UnblockOnHit / UnblockOnHit2", c -> c.releaseAndReuse("diamond_sword", ATTACK)),
      combat("KillAura SlowSpam", c -> c.releaseAndReuse("diamond_sword", NOTHING)),
      combat("NoSlow Sword Grim", c -> c.releaseAndReuse("diamond_sword", SWITCH_SLOTS)),
      combat("NoSlow Sword Grim plus Switch PreAttack", LegacyCombatScenarios::multipleSlotSwitches)
    );
  }

  @TestFactory
  List<DynamicTest> attackRates() {
    var tests = new ArrayList<DynamicTest>();
    // The limit setting alone does not imply a rate. Exercise streams that actually reach it.
    int serverLimit = 20;
    for (int rate = serverLimit + 1; rate <= 40; rate++) {
      int attacks = rate;
      tests.add(combat("AutoClicker / KillAura CPSLimiter " + attacks, c -> c.overClickLimit(serverLimit, attacks)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> multipleTargets() {
    var tests = new ArrayList<DynamicTest>();
    for (int maximum = 2; maximum <= 20; maximum++) {
      int count = maximum;
      tests.add(reach("KillAura Multi MaxTargets " + count, c -> c.multipleTargets(count)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> survivalReachControls() {
    return List.of(
      reach("Player at 3.0", LegacyReachScenarios::atReachLimit),
      block("Stone at 4.5", c -> c.atReachLimit(Material.STONE)),
      block("Chest at 4.5", c -> c.atReachLimit(Material.CHEST))
    );
  }

  @TestFactory
  List<DynamicTest> attackReach() {
    var tests = new ArrayList<DynamicTest>();
    // Simple, HazeRange, Grim, IntervalRange and Dual can all produce the same attack.
    for (int step = 3001; step <= 6000; step++) {
      double distance = step / 1000.0;
      String aliases = step <= 4500 && step % 10 == 0 ? " / Range Default, Dual" : "";
      tests.add(reach("KillAura Range " + distance + aliases, c -> c.extendedReach(distance)));
    }
    for (int step = 1; step <= 100; step++) {
      double expansion = step / 100.0;
      tests.add(reach("HitBox ExpandXZ " + expansion, c -> c.outsideHitbox(expansion, false)));
      tests.add(reach("HitBox ExpandY " + expansion, c -> c.outsideHitbox(expansion, true)));
    }
    tests.add(reach("KillAura / Range ThroughWalls", LegacyReachScenarios::throughSolidBlock));
    tests.add(reach("AntiFireBall NoRotate beyond reach", LegacyReachScenarios::distantFireball));
    tests.add(reach("AntiFireBall NoRotate outside aim", LegacyReachScenarios::missedFireball));
    return tests;
  }

  @TestFactory
  List<DynamicTest> playerActions() {
    return List.of(
      combat("MoreKB LessPacket while sprinting", c -> c.repeatedAction(START_SPRINTING)),
      combat("MoreKB Packet", c -> c.actionSequence(STOP_SPRINTING, START_SPRINTING)),
      combat("MoreKB DoublePacket", c -> c.actionSequence(STOP_SPRINTING, START_SPRINTING, STOP_SPRINTING, START_SPRINTING)),
      combat("Disabler Sneak StartStop / Sneak PrePostSpam", c -> c.actionSequence(PRESS_SHIFT_KEY, RELEASE_SHIFT_KEY)),
      combat("Sneak PrePostSpamOld", c -> c.actionSequence(RELEASE_SHIFT_KEY, PRESS_SHIFT_KEY, PRESS_SHIFT_KEY, RELEASE_SHIFT_KEY)),
      combat("Disabler Sneak Start", c -> c.repeatedAction(PRESS_SHIFT_KEY)),
      combat("Disabler Sneak Stop", c -> c.repeatedAction(RELEASE_SHIFT_KEY))
    );
  }

  @TestFactory
  List<DynamicTest> movementPackets() {
    var tests = new ArrayList<DynamicTest>();
    tests.add(movement("NoFall AAC3", c -> c.invalidPosition(POSITION, new Position(0.5, Double.NaN, 0.5))));
    for (var layout : List.of(POSITION, POSITION_LOOK)) {
      tests.add(movement("Disabler Tp " + layout, c -> c.invalidPosition(layout, new Position(1, 1, 1))));
      tests.add(movement("Teleport / VClip large displacement " + layout, c -> c.invalidPosition(layout, new Position(0.5, 128, 0.5))));
      tests.add(movement("NoFall NoGround on landing " + layout, c -> c.landing(layout)));
      tests.add(movement("Disabler Hover " + layout, c -> c.alternatingGround(layout)));
    }
    tests.add(movement("Disabler RoyalPixels", LegacyMovementScenarios::flightWithoutPermission));
    tests.add(movement("Disabler Ride / MinibloxMoveFix", c -> c.unmountedSteering(0.98F, 0, false, false)));
    tests.add(movement("NoSlow Input idle", c -> c.unmountedSteering(0, 0, false, false)));
    tests.add(movement("NoSlow Input diagonal jump", c -> c.unmountedSteering(1, -1, true, false)));
    tests.add(movement("NoSlow Input sneak", c -> c.unmountedSteering(-1, 1, false, true)));
    tests.add(movement("NoSlow Input jump and sneak", c -> c.unmountedSteering(0.5F, -0.5F, true, true)));
    for (var layout : List.of(FLYING, POSITION, LOOK, POSITION_LOOK)) {
      tests.add(movement("NoFall OnGround2, Verus, Vulcan / NoSlow / BugUp / Disabler OnGroundTrue " + layout,
        c -> c.groundFlag(layout, false, 4)));
      tests.add(movement("NoFall NoGround / Criticals PacketEdit / AntiHunger / Speed VulcanOnGround on level ground " + layout,
        c -> c.groundFlag(layout, true, 0)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> clientOptions() {
    var tests = new ArrayList<DynamicTest>();
    for (int distance = 2; distance <= 16; distance++) {
      int chunks = distance;
      String name = "GuiMove / ClientSpoofer RandomViewDistance " + chunks;
      tests.add(movement(name + " with chat colors", c -> c.settingsWhileMoving(chunks, true)));
      tests.add(movement(name + " without chat colors", c -> c.settingsWhileMoving(chunks, false)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> timerRates() {
    var tests = new ArrayList<DynamicTest>();
    // The trigger (velocity, damage, blink or item use) does not change the rate on the wire.
    for (int percent = 101; percent <= 1000; percent++) {
      int rate = percent;
      String aliases = rate <= 200 ? " / NoSlow TimerSword, TimerBow, TimerRest" : "";
      tests.add(timing("Timer " + rate + "%" + aliases, c -> c.acceleratedClock(rate)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> movementTiming() {
    var tests = new ArrayList<DynamicTest>();
    // Detecting the first excess tick also covers every longer burst with this prefix.
    for (var layout : List.of(FLYING, POSITION, LOOK, POSITION_LOOK)) {
      String aliases = switch (layout) {
        case FLYING -> " / AntiFire / Regen Default / FastUse Packet, NewPacket, TimeManipulation"
          + " / NoFall OnGround1, Stop / Spider Jump / Fly AirJump";
        case POSITION -> " / Step / Criticals / SelfDamage / TPAura / Speed Interact / Velocity Spoof";
        case POSITION_LOOK -> " / Regen, FastUse Grim-1.17 / Velocity Grim117 / Spider, FastLadder Position";
        default -> "";
      };
      String name = "TimerRange / Regen Legit / FastUse Legit extra " + layout + aliases;
      tests.add(timing(name, c -> c.extraTick(layout)));
    }
    tests.add(timing("AutoPot extra look", LegacyTimingScenarios::extraDownwardLook));
    return tests;
  }

  @TestFactory
  List<DynamicTest> combatTiming() {
    var tests = new ArrayList<DynamicTest>();
    for (int delay = 1; delay <= 50; delay++) {
      int ticks = delay;
      tests.add(timing("PulseBlink combat LagTicks " + ticks, c -> c.combatPauses(ticks)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> serverReplies() {
    return List.of(
      feedback("Disabler MMCReachSemi / selective transaction loss", LegacyFeedbackScenarios::skippedConfirmation),
      feedback("Disabler PingSpoof / GrimSpec / Blink sustained feedback loss", LegacyFeedbackScenarios::stalledConfirmation),
      feedback("Disabler Spectate", LegacyFeedbackScenarios::spectateOutsideSpectator),
      feedback("Resource pack offered by server", LegacyFeedbackScenarios::offeredPackStatus),
      feedback("Disabler ResourcePack", LegacyFeedbackScenarios::unsolicitedPackStatus)
    );
  }

  @TestFactory
  List<DynamicTest> miningPackets() {
    var tests = new ArrayList<DynamicTest>();
    tests.add(mining("Disabler KarhuClicking miss", c -> c.distantStarts(false)));
    tests.add(mining("Disabler KarhuClicking entity", c -> c.distantStarts(true)));
    tests.add(mining("Phase ClipDownByBreaking / Disabler cancel start",
      c -> c.stopWithoutStart(new BlockPosition(0, 63, 1), Direction.UP)));
    tests.add(mining("FastLadder Vulcan", c -> c.stopWithoutStart(new BlockPosition(0, 65, 0), Direction.DOWN)));
    for (int delay = 0; delay < 5; delay++) {
      int ticks = delay;
      tests.add(mining("FastBreak BlockHitDelay " + ticks, c -> c.shortenedCooldown(ticks)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> miningDurations() {
    var tests = new ArrayList<DynamicTest>();
    // Simple, Expert, dedicated tool, haste and multiplier choices collapse to a start/stop interval.
    // Sweep all shorter intervals, including combinations of InAirMultiplier and IgnoreMiningFatigue.
    for (var conditions : LegacyMiningScenarios.Conditions.values()) {
      for (int duration = 1; duration < conditions.normalTicks; duration++) {
        int ticks = duration;
        String setting = ticks == 1 ? "FastBreak Instant / Fucker Break" : "FastBreak";
        tests.add(mining(setting + " " + conditions + " " + ticks + " of " + conditions.normalTicks + " ticks",
          c -> c.acceleratedBreak(ticks, conditions)));
      }
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> containerTiming() {
    var tests = new ArrayList<DynamicTest>();
    tests.add(inventory("ChestStealer Instant Basic", c -> c.rapidTransfers(0, true)));
    tests.add(inventory("ChestStealer Instant Random", c -> c.rapidTransfers(0, false)));
    for (int rate = 20; rate <= 40; rate++) {
      int clicks = rate;
      tests.add(inventory("ChestStealer Basic / Nearest " + clicks + " CPS", c -> c.rapidTransfers(clicks, true)));
      tests.add(inventory("ChestStealer Random across chest " + clicks + " CPS", c -> c.rapidTransfers(clicks, false)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> inventoryPackets() {
    return List.of(
      inventory("GuiMove NoInvPacket / AutoSoup pickup", c -> c.clickWithoutOpen(PICKUP)),
      inventory("AutoArmor / InvManager Basic quick move", c -> c.clickWithoutOpen(QUICK_MOVE)),
      inventory("InvCleaner / InvManager Basic swap", c -> c.clickWithoutOpen(SWAP)),
      inventory("AutoArmor / InvCleaner Basic throw", c -> c.clickWithoutOpen(THROW)),
      inventory("SpoofInv immediate close", LegacyInventoryScenarios::instantClose),
      inventory("KillAura InInv / Disabler cancel close", LegacyInventoryScenarios::attackWhileOpen),
      inventory("GuiMove / Xcarry rotate without close", c -> c.rotateWithOpenInventory(false)),
      inventory("GuiMove RotateOnlyAtClick", c -> c.rotateWithOpenInventory(true))
    );
  }

  @TestFactory
  List<DynamicTest> inventoryMovement() {
    var tests = new ArrayList<DynamicTest>();
    for (int forward : List.of(-1, 0, 1)) {
      for (int strafe : List.of(-1, 0, 1)) {
        if (forward == 0 && strafe == 0) {
          continue;
        }
        String keys = " forward " + forward + " strafe " + strafe;
        tests.add(inventory("GuiMove" + keys, c -> c.movingClick(forward, strafe, false)));
        tests.add(inventory("GuiMove Sneak" + keys, c -> c.movingClick(forward, strafe, true)));
      }
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> itemUse() {
    var tests = new ArrayList<DynamicTest>();
    tests.add(item("Bow without ammunition", c -> c.unusableItem("bow")));
    tests.add(item("Ordinary food at full hunger", c -> c.unusableItem("apple")));
    // Slot sends the current index in all four phases. The held stack is absent on this packet.
    for (int index = 0; index < 9; index++) {
      int selected = index;
      tests.add(item("NoSlow Slot " + selected, c -> c.repeatedSelection(selected)));
    }
    // Rest includes food with and without a hunger requirement, drinks and milk.
    for (String stack : List.of("apple", "golden_apple")) {
      tests.add(item("NoSlow Rest GrimDrop " + stack, c -> c.dropWhileEating(stack)));
    }
    for (String stack : List.of("diamond_sword", "bow", "golden_apple", "apple", "potion", "milk_bucket")) {
      String name = "NoSlow " + stack + " ";
      if (!stack.equals("diamond_sword") && !stack.equals("bow")) {
        tests.add(item(name + "Rest UnToggle", c -> c.invalidRelease(stack, Direction.UP)));
      }
      tests.add(item(name + "Slowdown / Sprint", c -> c.uninterruptedUse(stack)));
      tests.add(item(name + "Switch empty", c -> c.switchBackDuringUse(stack, true)));
      tests.add(item(name + "Switch occupied", c -> c.switchBackDuringUse(stack, false)));
      tests.add(item(name + "Spam / Disabler Place2 during use", c -> c.repeatedUse(stack, 1)));
      if (!stack.equals("diamond_sword")) {
        tests.add(item(name + "SwitchCustom", c -> c.repeatedUse(stack, 2)));
      }
      tests.add(item(name + "Toggle", c -> c.useAndReleaseBeforeMovement(stack)));
      tests.add(item(name + "InvalidPacket NullItem", c -> c.missingCarriedStack(stack)));
    }
    return tests;
  }

  @TestFactory
  List<DynamicTest> directUsePackets() {
    var tests = new ArrayList<DynamicTest>();
    for (String stack : List.of("diamond_sword", "bow", "golden_apple")) {
      String name = "NoSlow " + stack + " InvalidPacket ";
      tests.add(block(name + "CustomBlockPos", c -> c.nonCanonicalAirUse(stack, BlockPosition.ORIGIN, RawVector3d.ZERO)));
      tests.add(block(name + "nearby CustomBlockPos", c -> c.nearbyAirUse(stack)));
      tests.add(block(name + "CustomFacing X", c -> c.nonCanonicalAirUse(stack, AIR_USE, new RawVector3d(0.5, 0, 0))));
      tests.add(block(name + "CustomFacing Y", c -> c.nonCanonicalAirUse(stack, AIR_USE, new RawVector3d(0, 0.0625, 0))));
      tests.add(block(name + "CustomFacing Z", c -> c.nonCanonicalAirUse(stack, AIR_USE, new RawVector3d(0, 0, 15.9375))));
    }
    tests.add(block("Disabler Place3", c -> c.nonCanonicalAirUse("water_bucket", AIR_USE, new RawVector3d(0, 0.5, 0))));
    return tests;
  }

  @TestFactory
  List<DynamicTest> blockInteractions() {
    var tests = new ArrayList<DynamicTest>();
    for (int step = 451; step <= 600; step++) {
      double distance = step / 100.0;
      tests.add(block("Range BuildRange " + distance, c -> c.outOfRange(Material.STONE, distance)));
      tests.add(block("ChestAura Range " + distance, c -> c.outOfRange(Material.CHEST, distance)));
    }
    tests.add(block("ChestAura ThroughWalls", LegacyBlockScenarios::obstructedChest));
    tests.add(block("Disabler Place1", LegacyBlockScenarios::mismatchedPlacements));
    tests.add(block("Scaffold hidden face", LegacyBlockScenarios::hiddenFace));
    tests.add(block("Velocity Grim117 dig at feet", LegacyBlockScenarios::digInAir));
    return tests;
  }

  @TestFactory
  List<DynamicTest> placementPackets() {
    var tests = new ArrayList<DynamicTest>();
    for (Direction face : Direction.values()) {
      String aliases = face == Direction.UP ? " / Sword InvalidDelay / Bow Place / Rest Spam2" : "";
      tests.add(block("NoSlow EditFacing " + face + aliases, c -> c.distantBlockFace(face)));
    }
    for (double coordinate : new double[]{1.0625, 10, 15.9375}) {
      // Negative client coordinates wrap as unsigned sixteenths on this wire layout.
      tests.add(block("NoSlow CustomFacing X " + coordinate, c -> c.invalidBlockCursor(new RawVector3d(coordinate, 0.5, 0))));
      tests.add(block("NoSlow CustomFacing Y " + coordinate, c -> c.invalidBlockCursor(new RawVector3d(0.5, coordinate, 0))));
      tests.add(block("NoSlow CustomFacing Z " + coordinate, c -> c.invalidBlockCursor(new RawVector3d(0.5, 0.5, coordinate))));
    }
    return tests;
  }
}

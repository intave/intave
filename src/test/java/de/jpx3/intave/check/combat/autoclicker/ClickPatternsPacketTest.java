/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.check.combat.autoclicker;

import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.CheckViolationLevelDecrementer;
import de.jpx3.intave.check.combat.Autoclicker;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.module.violation.ViolationProcessor;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.mutable.MutableArmAnimationPacket;
import de.jpx3.intave.packet.contract.mutable.MutableBlockDigPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityUsePacket;
import de.jpx3.intave.packet.contract.mutable.MutableHeldItemSlotInPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerLookPacket;
import de.jpx3.intave.packet.contract.mutable.MutableUseItemOnPacket;
import de.jpx3.intave.packet.contract.mutable.MutableUseItemPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerMovement;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.BlockCacheEntry;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.EntityUseAction;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import static de.jpx3.intave.check.combat.autoclicker.TickAlignedHistoryBlueprint.TickAction.*;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_12_2;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;
import static org.junit.jupiter.api.Assertions.*;

final class ClickPatternsPacketTest {
  private final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
  private MinecraftVersion savedVersion;
  private Autoclicker parent;

  @BeforeEach
  void setUp() throws Exception {
    savedVersion = (MinecraftVersion) field(MinecraftVersion.class, "currentVersion").get(null);
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    // The normal check constructor reads its settings from a running Bukkit plugin.
    parent = (Autoclicker) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(Autoclicker.class, Object.class.getConstructor()).newInstance();
    field(Check.class, "enabled").set(parent, true);
    field(Check.class, "configurationKey").set(parent, "autoclicker");
    field(Autoclicker.class, "decrementer").set(parent, new CheckViolationLevelDecrementer(parent, 1));
    linker.linkSubscriptionsIn(parent);
  }

  @AfterEach
  void tearDown() throws Exception {
    linker.disable();
    field(MinecraftVersion.class, "currentVersion").set(null, savedVersion);
  }

  @Test
  void swingReachesEachIntervalCheckOnceIncludingWhenCancelled() throws Exception {
    User user = user(47);
    var checks = List.of(new Deviation(parent), new Entropy(parent), new Fluctuation(parent),
      new Repetitive(parent), new Kurtosis(parent));
    checks.forEach(linker::linkSubscriptionsIn);
    var swing = new PacketReceiveEvent(user, WirePackets.createPlayPacket(ARM_ANIMATION, 47), true);
    PacketEventBus.dispatch(swing);
    for (var check : checks) {
      var meta = check.metaOf(user);
      assertTrue(field(meta.getClass(), "lastSwing").getLong(meta) > 0);
      // Only the first swing, with no previous timestamp, leaves the sample queue empty.
      assertTrue(((Collection<?>) field(meta.getClass(), "attacks").get(meta)).isEmpty());
    }
    assertTrue(user.meta().violationLevel().violationLevel.containsKey("autoclicker"));
  }

  @Test
  void patternDetectionRespectsTheClientProtocolCutoff() throws Exception {
    withReportCounter(reports -> {
      parent.makeDetection(user(VER_1_13), "kurtosis", "h:1", 2.5);
      assertEquals(0, reports.get());
      parent.makeDetection(user(VER_1_12_2), "kurtosis", "h:1", 2.5);
      assertEquals(1, reports.get());
    });
  }

  @Test
  void fishingRodExemptsOnlySwingsWithTheRodSelectedAndAcknowledged() throws Exception {
    User user = user(47);
    var check = new Kurtosis(parent);
    linker.linkSubscriptionsIn(check);
    var inventory = user.meta().inventory();
    inventory.setHeldItemSlot(1);
    var rod = new ItemStack(MinecraftKey.withDefaultNamespace("fishing_rod"), 1, 47);
    inventory.playerInventory().restoreContents(Collections.singletonMap(1, null));
    Runnable equip = inventory.playerInventory().update(47, 0, false, Map.of(37, rod), false, null);
    var meta = check.metaOf(user);
    var attacks = (Collection<?>) field(meta.getClass(), "attacks").get(meta);
    receive(user, ARM_ANIMATION);
    receive(user, ARM_ANIMATION);
    assertEquals(1, attacks.size());
    equip.run();
    receive(user, ARM_ANIMATION);
    assertTrue(attacks.isEmpty());
    inventory.setHeldItemSlot(0);
    receive(user, ARM_ANIMATION);
    assertEquals(1, attacks.size());
  }

  @Test
  void historyKeepsAttackPrecedenceAndSamplesDigStateAfterDownstreamProcessing() {
    var bursts = new Bursts(parent);
    var equalDelay = new EqualDelay(parent);
    linker.linkSubscriptionsIn(bursts);
    linker.linkSubscriptionsIn(equalDelay);
    User user = user(47);
    var histories = List.of(bursts.metaOf(user), equalDelay.metaOf(user));

    receive(user, ARM_ANIMATION);
    MutableEntityUsePacket use = WirePackets.createPlayPacket(USE_ENTITY, 47);
    use.setAction(EntityUseAction.INTERACT);
    receive(user, USE_ENTITY, use);
    receive(user, FLYING);
    use.setAction(EntityUseAction.ATTACK);
    receive(user, USE_ENTITY, use);
    receive(user, USE_ENTITY, use);
    receive(user, ARM_ANIMATION);
    MutableBlockDigPacket dig = WirePackets.createPlayPacket(BLOCK_DIG, 47);
    dig.setAction(PlayerDigAction.START_DESTROY_BLOCK);
    receive(user, BLOCK_DIG, dig);
    user.meta().attack().inBreakProcess = true;
    // An empty-hand drop is ignored. Its downstream processing must not overwrite the previous dig sample.
    user.meta().inventory().playerInventory().restoreContents(Collections.singletonMap(0, null));
    dig.setAction(PlayerDigAction.DROP_ITEM);
    receive(user, BLOCK_DIG, dig);
    user.meta().attack().inBreakProcess = false;
    receive(user, POSITION);
    dig.setAction(PlayerDigAction.STOP_DESTROY_BLOCK);
    receive(user, BLOCK_DIG, dig);
    receive(user, LOOK);
    receive(user, POSITION_LOOK);

    for (TickAlignedMeta meta : histories) {
      int start = meta.historyLength - 4;
      assertEquals(4, meta.tickCount);
      assertEquals(List.of(CLICK, ATTACK, PLACE, NOTHING), meta.tickActions.subList(start, meta.historyLength));
      assertEquals(List.of(1, 2, 1, 0), meta.tickIntensity.subList(start, meta.historyLength));
      assertEquals(List.of(false, true, false, false), meta.inBlockBreak.subList(start, meta.historyLength));
    }
  }

  @Test
  void modernHistoryAccumulatesActionsUntilTickEndAndRecordsIdleTicks() {
    User user = user(776);
    var bursts = new Bursts(parent);
    linker.linkSubscriptionsIn(bursts);
    var meta = bursts.metaOf(user);
    receive(user, ATTACK_ENTITY);
    assertEquals(0, meta.attacks);
    receive(user, ARM_ANIMATION);
    receive(user, POSITION);
    receive(user, ARM_ANIMATION);
    receive(user, LOOK);
    receive(user, VEHICLE_MOVE);
    assertEquals(0, meta.tickCount);
    receive(user, CLIENT_TICK_END);
    assertEquals(1, meta.tickCount);
    assertEquals(CLICK, meta.tickActions.getLast());
    assertEquals(2, meta.tickIntensity.getLast());
    receive(user, CLIENT_TICK_END);
    assertEquals(2, meta.tickCount);
    assertEquals(NOTHING, meta.tickActions.getLast());
    assertEquals(0, meta.tickIntensity.getLast());
  }

  @Test
  void throwingExperienceBottlesAtTheFloorDoesNotProduceAttackBursts() throws Exception {
    var bursts = new Bursts(parent);
    linker.linkSubscriptionsIn(bursts);
    withReportCounter(reports -> {
      User user = user(774);
      user.meta().inventory().playerInventory().restoreContents(Map.of(0,
        new ItemStack(MinecraftKey.withDefaultNamespace("experience_bottle"), 32, 774)));
      // 1.21.11 startUseItem tries the floor first. The bottle succeeds on direct use and swings.
      // Three runs of six individual presses in two seconds, with a pause between runs.
      for (int tick = 0; tick < 40; tick++) {
        long first = 4L * tick + 1;
        if (tick < 36 && tick % 13 < 6) {
          MutableUseItemOnPacket floor = WirePackets.createPlayPacket(USE_ITEM_ON, 774);
          floor.setHand(PlayerHand.MAIN_HAND);
          floor.setBlockPosition(new BlockPosition(0, 63, 0));
          floor.setDirection(Direction.UP);
          PacketEventBus.dispatch(new PacketReceiveEvent(user, floor, false, first));
          useMainHand(user, first + 1);
          swing(user, first + 2, PlayerHand.MAIN_HAND);
        }
        PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 774), false, first + 3));
      }
      assertEquals(0, reports.get());
      assertTrue(bursts.metaOf(user).tickActions.stream().allMatch(action -> action == NOTHING));
    });
  }

  @Test
  void aBottleUseOnlyAccountsForItsOwnAnimation() {
    var bursts = new Bursts(parent);
    linker.linkSubscriptionsIn(bursts);
    for (int protocol : new int[]{768, 774, 776, 777}) {
      User user = user(protocol);
      var inventory = user.meta().inventory().playerInventory();
      var meta = bursts.metaOf(user);
      inventory.restoreContents(Map.of(0, new ItemStack(MinecraftKey.withDefaultNamespace("experience_bottle"), 8, protocol)));
      useMainHand(user, 1);
      if (protocol == 777) {
        PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(PUNCH, protocol), false, 2));
        assertEquals(1, meta.clicks);
        continue;
      }
      swing(user, 2, PlayerHand.MAIN_HAND);
      assertEquals(0, meta.clicks);
      swing(user, 3, PlayerHand.MAIN_HAND);
      assertEquals(1, meta.clicks);
      useMainHand(user, 4);
      swing(user, 5, PlayerHand.OFF_HAND);
      assertEquals(2, meta.clicks);
      useMainHand(user, 6);
      swing(user, 8, PlayerHand.MAIN_HAND);
      assertEquals(3, meta.clicks);
      inventory.restoreContents(Map.of(0, new ItemStack(MinecraftKey.withDefaultNamespace("stick"), 1, protocol)));
      useMainHand(user, 9);
      swing(user, 10, PlayerHand.MAIN_HAND);
      assertEquals(4, meta.clicks);
    }
  }

  @Test
  void attacksDuringBottleThrowsStillTriggerBurstDetection() throws Exception {
    var bursts = new Bursts(parent);
    linker.linkSubscriptionsIn(bursts);
    withReportCounter(reports -> {
      User user = user(774);
      user.meta().inventory().playerInventory().restoreContents(Map.of(0,
        new ItemStack(MinecraftKey.withDefaultNamespace("experience_bottle"), 32, 774)));
      MutableEntityUsePacket hit = WirePackets.createPlayPacket(USE_ENTITY, 774);
      hit.setAction(EntityUseAction.ATTACK);
      for (int tick = 0; tick < 40; tick++) {
        long first = 5L * tick + 1;
        if (tick < 21) {
          PacketEventBus.dispatch(new PacketReceiveEvent(user, hit, false, first));
          swing(user, first + 1, PlayerHand.MAIN_HAND);
          useMainHand(user, first + 2);
          swing(user, first + 3, PlayerHand.MAIN_HAND);
        }
        PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 774), false, first + 4));
      }
      assertEquals(1, reports.get());
    });
  }

  @Test
  void placingOrInteractingWithBlocksDoesNotProduceAttackBursts() throws Exception {
    var bursts = new Bursts(parent);
    linker.linkSubscriptionsIn(bursts);
    withReportCounter(reports -> {
      User user = user(774);
      // 1.21.11 startUseItem sends UseItemOn immediately followed by Swing for placements and block interactions.
      for (int tick = 0; tick < 40; tick++) {
        long first = 6L * tick + 1;
        if (tick < 36 && tick % 13 < 6) {
          useOnBlock(user, first, PlayerHand.MAIN_HAND);
          swing(user, first + 1, PlayerHand.MAIN_HAND);
          if (tick % 2 == 0) {
            useOnBlock(user, first + 2, PlayerHand.MAIN_HAND);
            swing(user, first + 3, PlayerHand.MAIN_HAND);
          }
        }
        PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 774), false, first + 5));
      }
      assertEquals(0, reports.get());
      assertTrue(bursts.metaOf(user).tickActions.stream().allMatch(action -> action == NOTHING));
    });
  }

  @Test
  void aBlockUseOnlyAccountsForItsOwnAnimation() {
    var bursts = new Bursts(parent);
    linker.linkSubscriptionsIn(bursts);
    for (int protocol : new int[]{768, 774, 776, 777}) {
      User user = user(protocol);
      var meta = bursts.metaOf(user);
      useOnBlock(user, 1, PlayerHand.MAIN_HAND);
      if (protocol == 777) {
        PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(PUNCH, protocol), false, 2));
        assertEquals(1, meta.clicks);
        continue;
      }
      swing(user, 2, PlayerHand.MAIN_HAND);
      assertEquals(0, meta.clicks);
      swing(user, 3, PlayerHand.MAIN_HAND);
      assertEquals(1, meta.clicks);
      useOnBlock(user, 4, PlayerHand.MAIN_HAND);
      swing(user, 5, PlayerHand.OFF_HAND);
      assertEquals(2, meta.clicks);
      useOnBlock(user, 6, PlayerHand.MAIN_HAND);
      swing(user, 8, PlayerHand.MAIN_HAND);
      assertEquals(3, meta.clicks);
    }
  }

  @Test
  void legacyBlockPlacementsAndEntityInteractionsDoNotProduceAttackBursts() throws Exception {
    var bursts = new Bursts(parent);
    linker.linkSubscriptionsIn(bursts);
    withReportCounter(reports -> {
      User legacy = user(47);
      for (int tick = 0; tick < 40; tick++) {
        long first = 4L * tick + 1;
        if (tick < 36 && tick % 13 < 6) {
          useOnBlock(legacy, first, null);
          swing(legacy, first + 1, null);
        }
        PacketEventBus.dispatch(new PacketReceiveEvent(legacy, WirePackets.createPlayPacket(FLYING, 47), false, first + 2));
      }
      assertEquals(0, reports.get());
      assertTrue(bursts.metaOf(legacy).tickActions.stream().allMatch(action -> action == NOTHING));

      User modern = user(774);
      for (int tick = 0; tick < 40; tick++) {
        long first = 5L * tick + 1;
        if (tick < 36 && tick % 13 < 6) {
          interactEntity(modern, first, EntityUseAction.INTERACT_AT, PlayerHand.MAIN_HAND);
          interactEntity(modern, first + 1, EntityUseAction.INTERACT, PlayerHand.MAIN_HAND);
          swing(modern, first + 2, PlayerHand.MAIN_HAND);
        }
        PacketEventBus.dispatch(new PacketReceiveEvent(modern, WirePackets.createPlayPacket(CLIENT_TICK_END, 774), false, first + 3));
      }
      assertEquals(0, reports.get());
      assertTrue(bursts.metaOf(modern).tickActions.stream().allMatch(action -> action == NOTHING));
    });
  }

  @Test
  void entityInteractionAndLegacyBlockUseOnlyAccountForTheirOwnAnimation() {
    var bursts = new Bursts(parent);
    linker.linkSubscriptionsIn(bursts);

    User legacy = user(47);
    var legacyMeta = bursts.metaOf(legacy);
    useOnBlock(legacy, 1, null);
    swing(legacy, 2, null);
    assertEquals(0, legacyMeta.clicks);
    swing(legacy, 3, null);
    assertEquals(1, legacyMeta.clicks);
    MutableUseItemOnPacket airUse = WirePackets.createPlayPacket(USE_ITEM_ON, 47);
    airUse.setBlockPosition(new BlockPosition(-1, -1, -1));
    airUse.clearDirection();
    PacketEventBus.dispatch(new PacketReceiveEvent(legacy, airUse, false, 4));
    swing(legacy, 5, null);
    assertEquals(2, legacyMeta.clicks);

    User modern = user(774);
    var modernMeta = bursts.metaOf(modern);
    interactEntity(modern, 1, EntityUseAction.INTERACT_AT, PlayerHand.MAIN_HAND);
    interactEntity(modern, 2, EntityUseAction.INTERACT, PlayerHand.MAIN_HAND);
    swing(modern, 3, PlayerHand.MAIN_HAND);
    assertEquals(0, modernMeta.clicks);
    swing(modern, 4, PlayerHand.MAIN_HAND);
    assertEquals(1, modernMeta.clicks);
    interactEntity(modern, 5, EntityUseAction.INTERACT, PlayerHand.MAIN_HAND);
    swing(modern, 6, PlayerHand.OFF_HAND);
    assertEquals(2, modernMeta.clicks);
    interactEntity(modern, 7, EntityUseAction.INTERACT, PlayerHand.MAIN_HAND);
    swing(modern, 9, PlayerHand.MAIN_HAND);
    assertEquals(3, modernMeta.clicks);

    User punch = user(777);
    interactEntity(punch, 1, EntityUseAction.INTERACT_AT, PlayerHand.MAIN_HAND);
    PacketEventBus.dispatch(new PacketReceiveEvent(punch, WirePackets.createPlayPacket(PUNCH, 777), false, 2));
    assertEquals(1, bursts.metaOf(punch).clicks);
  }

  private static void interactEntity(User user, long number, EntityUseAction action, PlayerHand hand) {
    MutableEntityUsePacket interact = WirePackets.createPlayPacket(USE_ENTITY, user.protocolVersion());
    interact.setAction(action);
    if (hand != null) {
      interact.setHand(hand);
    }
    PacketEventBus.dispatch(new PacketReceiveEvent(user, interact, false, number));
  }

  private static void useOnBlock(User user, long number, PlayerHand hand) {
    MutableUseItemOnPacket block = WirePackets.createPlayPacket(USE_ITEM_ON, user.protocolVersion());
    if (hand != null) {
      block.setHand(hand);
    }
    block.setBlockPosition(new BlockPosition(0, 63, 0));
    block.setDirection(Direction.UP);
    PacketEventBus.dispatch(new PacketReceiveEvent(user, block, false, number));
  }

  private static void useMainHand(User user, long number) {
    MutableUseItemPacket use = WirePackets.createPlayPacket(USE_ITEM, user.protocolVersion());
    use.setHand(PlayerHand.MAIN_HAND);
    PacketEventBus.dispatch(new PacketReceiveEvent(user, use, false, number));
  }

  private static void swing(User user, long number, PlayerHand hand) {
    MutableArmAnimationPacket swing = WirePackets.createPlayPacket(ARM_ANIMATION, user.protocolVersion());
    if (hand != null) {
      swing.setHand(hand);
    }
    PacketEventBus.dispatch(new PacketReceiveEvent(user, swing, false, number));
  }

  @Test
  void serverNoticeInterruptingHeldMiningDoesNotTurnPastSwingsIntoClicks() throws Exception {
    var bursts = new Bursts(parent);
    linker.linkSubscriptionsIn(bursts);
    User user = user(777);
    withReportCounter(reports -> {
      // Keep the 22 idle ticks from MiningNoticeGameTest to align the 40-tick history windows.
      for (int tick = 0; tick < 22; tick++) receive(user, CLIENT_TICK_END);
      for (int hold = 0; hold < 2; hold++) {
        for (int tick = 0; tick < 100; tick++) {
          if (tick == 10) {
            mining(user, PlayerDigAction.START_DESTROY_BLOCK);
            receive(user, PUNCH);
          }
          if (tick >= 10 && tick <= 61) receive(user, PUNCH);
          if (tick == 97) mining(user, PlayerDigAction.ABORT_DESTROY_BLOCK);
          receive(user, CLIENT_TICK_END);
        }
      }
      receive(user, CLIENT_TICK_END);
      assertEquals(223, bursts.metaOf(user).tickCount);
      assertEquals(0, reports.get());
    });
  }

  @Test
  void legacyHeldAttackResumesMiningWithoutAnotherStart() throws Exception {
    MinecraftVersion.setCurrent(new MinecraftVersion("1.8.8"));
    var bursts = new Bursts(parent);
    linker.linkSubscriptionsIn(bursts);
    withReportCounter(reports -> {
      User user = miningUser(47);
      // 1.8.9 PlayerControllerMP.resetBlockRemoving leaves the target and tool intact.
      // Returning with attack held calls onPlayerDamageBlock directly, without clickMouse.
      for (int tick = 0; tick < 80; tick++) {
        if (tick == 28) {
          receive(user, ARM_ANIMATION);
          mining(user, PlayerDigAction.START_DESTROY_BLOCK);
        }
        if (tick == 34) {
          mining(user, PlayerDigAction.ABORT_DESTROY_BLOCK);
        }
        if ((tick >= 28 && tick < 34) || (tick >= 40 && tick < 64)) {
          receive(user, ARM_ANIMATION);
        }
        if (tick == 34 || tick == 40) {
          MutablePlayerLookPacket turn = WirePackets.createPlayPacket(LOOK, 47);
          Rotation view = new Rotation(0, tick == 34 ? -35 : 0);
          turn.setRotation(view);
          // Movement normally applies the new view before the click history's AFTER handler.
          user.meta().movement().setRotation(view);
          receive(user, LOOK, turn);
        } else {
          receive(user, FLYING);
        }
      }
      assertEquals(0, reports.get());
      assertFalse(user.meta().attack().inBreakProcess);
      assertTrue(bursts.metaOf(user).inBlockBreak.subList(0, 24).stream().allMatch(Boolean::booleanValue));
    });
  }

  @Test
  void legacyAbortDoesNotExcuseUnrelatedAnimations() throws Exception {
    enum Control { USE, ATTACK, DOUBLE, SLOT, AWAY, NO_TURN, EXPIRED }
    MinecraftVersion.setCurrent(new MinecraftVersion("1.8.8"));
    var bursts = new Bursts(parent);
    linker.linkSubscriptionsIn(bursts);
    withReportCounter(reports -> {
      for (Control control : Control.values()) {
        int before = reports.get();
        User user = miningUser(47);
        mining(user, PlayerDigAction.START_DESTROY_BLOCK);
        receive(user, ARM_ANIMATION);
        receive(user, FLYING);
        if (control != Control.NO_TURN) {
          user.meta().movement().setRotation(0, -35);
        }
        mining(user, PlayerDigAction.ABORT_DESTROY_BLOCK);
        int nextWindow = control == Control.EXPIRED ? 80 : 40;
        for (int tick = 1; tick < nextWindow; tick++) {
          receive(user, FLYING);
        }
        if (control != Control.AWAY) {
          user.meta().movement().setRotation(0, 0);
        }
        if (control == Control.SLOT) {
          selectSlot(user, 1);
        } else if (control == Control.USE) {
          useOnBlock(user, 1, PlayerHand.MAIN_HAND);
        }
        for (int tick = 0; tick < 40; tick++) {
          if (tick < 24) {
            if (control == Control.ATTACK) {
              MutableEntityUsePacket attack = WirePackets.createPlayPacket(USE_ENTITY, 47);
              attack.setAction(EntityUseAction.ATTACK);
              receive(user, USE_ENTITY, attack);
            } else if (control == Control.DOUBLE) {
              receive(user, ARM_ANIMATION);
            }
            receive(user, ARM_ANIMATION);
          }
          receive(user, FLYING);
        }
        assertEquals(before + 1, reports.get(), control.name());
      }
    });
  }

  @Test
  void lookingBackAtAnAbortedBlockCanResumePunchesWithoutAnotherStart() throws Exception {
    var bursts = new Bursts(parent);
    linker.linkSubscriptionsIn(bursts);
    withReportCounter(reports -> {
      User user = miningUser(777);
      // ResumedDigGameTest on 26.3. The first ten ticks of mining end with one ABORT.
      // Each return to the same face produces 24 punches but no further dig packets.
      for (int tick = 0; tick < 255; tick++) {
        boolean initial = tick >= 10 && tick < 20;
        boolean resumed = tick >= 26 && tick < 200 && (tick - 26) % 30 < 24;
        user.meta().movement().setRotation(0, initial || resumed ? 0 : -34.5f);
        if (tick == 10) {
          mining(user, PlayerDigAction.START_DESTROY_BLOCK);
          receive(user, PUNCH);
        }
        if (tick == 20) mining(user, PlayerDigAction.ABORT_DESTROY_BLOCK);
        if (initial || resumed) receive(user, PUNCH);
        receive(user, CLIENT_TICK_END);
        assertEquals(initial || resumed, bursts.metaOf(user).inBlockBreak.getLast(), "tick " + tick);
      }
      assertEquals(255, bursts.metaOf(user).tickCount);
      assertEquals(0, reports.get());
    });
  }

  @Test
  void changingFacesWhileResumingTheSameDigKeepsTheFollowingPunches() throws Exception {
    var bursts = new Bursts(parent);
    linker.linkSubscriptionsIn(bursts);
    withReportCounter(reports -> {
      User user = miningUser(777);
      // 26.3, holding attack on obsidian. A jump exposes the top, then the original face again.
      for (int tick = 0; tick < 256; tick++) {
        boolean digging = tick >= 10 && tick < 20 || tick >= 26 && tick < 50
          || tick >= 56 && tick < 58 || tick >= 62 && tick < 81
          || tick >= 87 && tick < 201 && (tick - 87) % 30 < 24;
        boolean above = tick == 56 || tick == 57;
        user.meta().movement().setPosition(0.5, above ? 65.24 : 64, 0.5);
        user.meta().movement().setRotation(0, above ? 24 : digging ? 0 : -34.5f);
        if (tick == 10) {
          mining(user, PlayerDigAction.START_DESTROY_BLOCK);
          receive(user, PUNCH);
        } else if (tick == 20) {
          mining(user, PlayerDigAction.ABORT_DESTROY_BLOCK);
        } else if (tick == 56 || tick == 62) {
          changeMiningFace(user, new BlockPosition(0, 65, 2), above ? Direction.UP : Direction.NORTH);
        }
        if (digging) {
          receive(user, PUNCH);
        }
        receive(user, CLIENT_TICK_END);
      }
      assertEquals(0, reports.get());
    });
  }

  @Test
  void aDirectionChangeMustMatchTheAbortedBlockAndHaveAPunch() throws Exception {
    var bursts = new Bursts(parent);
    linker.linkSubscriptionsIn(bursts);
    withReportCounter(reports -> {
      for (boolean sameBlock : new boolean[]{true, false}) {
        User user = miningUser(777);
        int before = reports.get();
        mining(user, PlayerDigAction.START_DESTROY_BLOCK);
        receive(user, PUNCH);
        receive(user, CLIENT_TICK_END);
        user.meta().movement().setRotation(0, -34.5f);
        mining(user, PlayerDigAction.ABORT_DESTROY_BLOCK);
        receive(user, CLIENT_TICK_END);
        user.meta().movement().setRotation(0, 0);
        changeMiningFace(user, new BlockPosition(0, 65, sameBlock ? 2 : 3), Direction.NORTH);
        if (!sameBlock) {
          receive(user, PUNCH);
        }
        receive(user, CLIENT_TICK_END);
        for (int tick = 3; tick < 80; tick++) {
          if (tick >= 40 && tick < 64) {
            receive(user, PUNCH);
          }
          receive(user, CLIENT_TICK_END);
        }
        assertEquals(before + 1, reports.get());
      }
    });
  }

  private static void changeMiningFace(User user, BlockPosition position, Direction face) {
    MutableBlockDigPacket dig = WirePackets.createPlayPacket(BLOCK_DIG, user.protocolVersion());
    dig.setAction(PlayerDigAction.CHANGE_DESTROY_DIRECTION);
    dig.setBlockPosition(position);
    dig.setDirection(face);
    receive(user, BLOCK_DIG, dig);
  }

  @Test
  void anAbortCannotHideUnrelatedClickBursts() throws Exception {
    enum Control { LOOKING_AWAY, ATTACK, SAME_VIEW, SLOT_CHANGE, ITEM_CHANGE, DOUBLE, ANIMATION, EXPIRED }
    var bursts = new Bursts(parent);
    linker.linkSubscriptionsIn(bursts);
    withReportCounter(reports -> {
      for (Control control : Control.values()) {
        User user = miningUser(control == Control.ANIMATION ? 776 : 777);
        Client swing = control == Control.ANIMATION ? ARM_ANIMATION : PUNCH;
        int before = reports.get();
        mining(user, PlayerDigAction.START_DESTROY_BLOCK);
        receive(user, swing);
        receive(user, CLIENT_TICK_END);
        if (control != Control.SAME_VIEW) user.meta().movement().setRotation(0, -34.5f);
        mining(user, PlayerDigAction.ABORT_DESTROY_BLOCK);
        int nextWindow = control == Control.EXPIRED ? 80 : 40;
        for (int tick = 1; tick < nextWindow; tick++) receive(user, CLIENT_TICK_END);
        if (control != Control.LOOKING_AWAY) user.meta().movement().setRotation(0, 0);
        if (control == Control.SLOT_CHANGE) selectSlot(user, 1);
        if (control == Control.ITEM_CHANGE) {
          user.meta().inventory().playerInventory().restoreContents(Collections.singletonMap(0, null));
        }
        for (int tick = 0; tick < 40; tick++) {
          if (tick < 24) {
            if (control == Control.ATTACK) receive(user, ATTACK_ENTITY);
            if (control == Control.DOUBLE) receive(user, PUNCH);
            receive(user, swing);
          }
          receive(user, CLIENT_TICK_END);
        }
        assertEquals(before + 1, reports.get(), control.name());
      }
    });
  }

  private User miningUser(int protocol) {
    var shape = BlockShapes.cubeAt(0, 65, 2);
    var obsidian = new BlockCacheEntry(shape, shape, Material.OBSIDIAN, 0);
    BlockCache blocks = (BlockCache) Proxy.newProxyInstance(BlockCache.class.getClassLoader(),
      new Class<?>[]{BlockCache.class}, (proxy, method, args) -> {
        assertEquals("peekStateAt", method.getName());
        assertArrayEquals(new Object[]{0, 65, 2}, args);
        return obsidian;
      });
    User user = UserFactory.createTestUserFor(player(), (ignored, method) -> switch (method) {
      case "protocolVersion" -> protocol;
      case "blockCache" -> blocks;
      default -> null;
    });
    var pickaxe = new ItemStack(MinecraftKey.withDefaultNamespace("diamond_pickaxe"), 1, protocol);
    user.meta().inventory().playerInventory().restoreContents(Map.of(0, pickaxe));
    user.meta().movement().setPosition(0.5, 64, 0.5);
    user.meta().movement().setRotation(0, 0);
    return user;
  }

  @Test
  void sameSwingBurstOutsideMiningStillReports() throws Exception {
    var bursts = new Bursts(parent);
    linker.linkSubscriptionsIn(bursts);
    User user = user(777);
    withReportCounter(reports -> {
      // Same 26 swings followed by 14 idle ticks as the observed violation window.
      for (int tick = 0; tick < 40; tick++) {
        if (tick < 26) receive(user, PUNCH);
        receive(user, CLIENT_TICK_END);
      }
      assertEquals(1, reports.get());
    });
  }

  @Test
  void miningHistoryExcludesOnlySwingsAndKeepsExplicitAttacks() throws Exception {
    var bursts = new Bursts(parent);
    linker.linkSubscriptionsIn(bursts);
    withReportCounter(reports -> {
      for (int protocol : new int[]{47, 774}) {
        Client tickEnd = protocol == 47 ? FLYING : CLIENT_TICK_END;
        for (boolean attacking : new boolean[]{false, true}) {
          User user = user(protocol);
          int before = reports.get();
          // Start in the previous window so the dig itself cannot mask the result.
          for (int tick = 0; tick < 39; tick++) receive(user, tickEnd);
          mining(user, PlayerDigAction.START_DESTROY_BLOCK);
          receive(user, tickEnd);
          MutableEntityUsePacket attack = WirePackets.createPlayPacket(USE_ENTITY, protocol);
          attack.setAction(EntityUseAction.ATTACK);
          for (int tick = 0; tick < 40; tick++) {
            if (tick < 26) {
              if (attacking) receive(user, USE_ENTITY, attack);
              receive(user, ARM_ANIMATION);
            }
            receive(user, tickEnd);
          }
          assertEquals(before + (attacking ? 1 : 0), reports.get(), "protocol " + protocol);
        }
      }
    });
  }

  @Test
  void firstLookAfterStandingStillCountsOnlyTheLastSecond() throws Exception {
    MinecraftVersion.setCurrent(new MinecraftVersion("1.21.1"));
    var clock = new AtomicLong(10_000);
    var limiter = new ClickSpeedLimiter(parent, 10, clock::get);
    linker.linkSubscriptionsIn(limiter);
    User user = user(767);
    MutableEntityUsePacket attack = WirePackets.createPlayPacket(USE_ENTITY, 767);
    attack.setAction(EntityUseAction.ATTACK);
    withReportCounter(reports -> {
      // Ten clicks per second. After stopping, LocalPlayer sends nothing until the camera turns.
      for (int tick = 0; tick <= 24; tick++) {
        clock.addAndGet(50);
        if (tick > 0 && tick % 2 == 0) receive(user, USE_ENTITY, attack);
        if (tick <= 12) {
          var move = (Packet & MutablePlayerMovement) WirePackets.createPlayPacket(POSITION, 767);
          move.setPosition(new Position(0, 64, tick * 0.1));
          receive(user, POSITION, move);
        }
      }
      MutablePlayerLookPacket look = WirePackets.createPlayPacket(LOOK, 767);
      look.setRotation(new Rotation(2, 0));
      receive(user, LOOK, look);
      assertEquals(0, reports.get());

      // Tick 25 expires a non-click tick, so this extra attack makes eleven.
      clock.addAndGet(50);
      receive(user, USE_ENTITY, attack);
      look.setRotation(new Rotation(4, 0));
      receive(user, LOOK, look);
      assertEquals(1, reports.get());
    });
  }

  @Test
  void lookingForOneTickDoesNotKeepAnExpiredAttack() throws Exception {
    MinecraftVersion.setCurrent(new MinecraftVersion("1.16.5"));
    var clock = new AtomicLong(10_000);
    var limiter = new ClickSpeedLimiter(parent, 20, clock::get);
    linker.linkSubscriptionsIn(limiter);
    User user = user(754);
    MutableEntityUsePacket attack = WirePackets.createPlayPacket(USE_ENTITY, 754);
    attack.setAction(EntityUseAction.ATTACK);
    withReportCounter(reports -> {
      for (int tick = 0; tick <= 22; tick++) {
        clock.addAndGet(50);
        if (tick > 0 && tick != 2) receive(user, USE_ENTITY, attack);
        if (tick >= 21) receive(user, USE_ENTITY, attack);
        if (tick == 19) {
          MutablePlayerLookPacket look = WirePackets.createPlayPacket(LOOK, 754);
          look.setRotation(new Rotation(2, 0));
          receive(user, LOOK, look);
        } else {
          var move = (Packet & MutablePlayerMovement) WirePackets.createPlayPacket(POSITION, 754);
          move.setPosition(new Position(0, 64, tick * 0.1));
          receive(user, POSITION, move);
        }
        // Tick one's click expires at tick 21. The next pair really exceeds the limit.
        assertEquals(tick == 22 ? 1 : 0, reports.get(), "tick " + tick);
      }
    });
  }

  @Test
  void spectatorCameraSelectionsDoNotBecomeASurvivalClickBurst() throws Exception {
    MinecraftVersion.setCurrent(new MinecraftVersion("1.21.11"));
    var limiter = new ClickSpeedLimiter(parent, 20);
    linker.linkSubscriptionsIn(limiter);
    User user = user(774);
    MutableEntityUsePacket attack = WirePackets.createPlayPacket(USE_ENTITY, user.protocolVersion());
    attack.setAction(EntityUseAction.ATTACK);
    withReportCounter(reports -> {
      user.meta().abilities().recordGameMode(GameMode.SPECTATOR).run();
      // 1.21.11 MultiPlayerGameMode.attack sends ATTACK even when selecting a spectator camera.
      for (int selection = 0; selection < 20; selection++) {
        receive(user, USE_ENTITY, attack);
        for (int tick = 0; tick < 20; tick++) receive(user, CLIENT_TICK_END);
      }
      user.meta().abilities().recordGameMode(GameMode.SURVIVAL).run();
      receive(user, USE_ENTITY, attack);
      receive(user, CLIENT_TICK_END);
      assertEquals(0, reports.get());
      assertEquals(1, Arrays.stream(limiter.metaOf(user).attackCountArray).sum());

      // Twenty more attacks in the same rolling second still cross the limit.
      for (int i = 0; i < 20; i++) receive(user, USE_ENTITY, attack);
      receive(user, CLIENT_TICK_END);
      assertEquals(1, reports.get());
    });
  }

  @Test
  void spectatorTicksAgePreviousAttacksAndIgnoreSelectionsBeforeTheModeChanges() throws Exception {
    var limiter = new ClickSpeedLimiter(parent, 20);
    linker.linkSubscriptionsIn(limiter);
    withReportCounter(reports -> {
      for (int protocol : new int[]{47, 774}) {
        User user = user(protocol);
        Client tick = protocol == 47 ? FLYING : CLIENT_TICK_END;
        MutableEntityUsePacket attack = WirePackets.createPlayPacket(USE_ENTITY, protocol);
        attack.setAction(EntityUseAction.ATTACK);
        user.meta().abilities().recordGameMode(GameMode.SURVIVAL).run();
        receive(user, USE_ENTITY, attack);
        receive(user, tick);

        user.meta().abilities().recordGameMode(GameMode.SPECTATOR).run();
        for (int i = 0; i < 20; i++) receive(user, tick);
        assertEquals(0, Arrays.stream(limiter.metaOf(user).attackCountArray).sum());

        // The server can return the spectator to survival before the next tick boundary.
        receive(user, USE_ENTITY, attack);
        user.meta().abilities().recordGameMode(GameMode.SURVIVAL).run();
        receive(user, tick);
        assertEquals(0, Arrays.stream(limiter.metaOf(user).attackCountArray).sum());
      }
      assertEquals(0, reports.get());
    });
  }

  private static void selectSlot(User user, int index) {
    MutableHeldItemSlotInPacket slot = WirePackets.createPlayPacket(HELD_ITEM_SLOT_IN, user.protocolVersion());
    slot.setSlot(index);
    receive(user, HELD_ITEM_SLOT_IN, slot);
  }

  private static void mining(User user, PlayerDigAction action) {
    MutableBlockDigPacket dig = WirePackets.createPlayPacket(BLOCK_DIG, user.protocolVersion());
    dig.setAction(action);
    dig.setBlockPosition(new BlockPosition(0, 65, 2));
    receive(user, BLOCK_DIG, dig);
    // Interaction normally updates this downstream of the click history's BEFORE listener.
    user.meta().attack().inBreakProcess = action == PlayerDigAction.START_DESTROY_BLOCK;
  }

  private void withReportCounter(Consumer<AtomicInteger> assertions) throws Exception {
    var server = field(Bukkit.class, "server");
    var previous = server.get(null);
    var reports = new AtomicInteger();
    try (var modules = new NativeFeedbackTestSupport()) {
      modules.register(new ViolationProcessor());
      modules.register(new PacketLogging());
      // The violation processor looks up an offline player once per report.
      server.set(null, Proxy.newProxyInstance(Server.class.getClassLoader(), new Class<?>[]{Server.class},
        (proxy, method, args) -> {
          if (method.getName().equals("getPlayer")) reports.incrementAndGet();
          return null;
        }));
      assertions.accept(reports);
    } finally {
      server.set(null, previous);
    }
  }

  private User user(int protocol) {
    return UserFactory.createTestUserFor(player(), protocol);
  }

  private Player player() {
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    UUID id = UUID.randomUUID();
    return FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getUniqueId" -> id;
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    });
  }

  private static void receive(User user, Client type) {
    receive(user, type, WirePackets.createPlayPacket(type, user.protocolVersion()));
  }

  private static void receive(User user, Client type, Packet packet) {
    assertSame(type, packet.type());
    PacketEventBus.dispatch(new PacketReceiveEvent(user, packet));
  }

  private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
    Field field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }
}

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

package de.jpx3.intave.check.interaction.interaction;

import ac.intave.access.event.CorrectionType;
import de.jpx3.intave.block.cache.MockFullBlockStaticPlane;
import de.jpx3.intave.block.mining.MiningSpeed;
import de.jpx3.intave.block.variant.BlockVariantNativeAccess;
import de.jpx3.intave.item.ItemEnchantments;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.combat.Killaura;
import de.jpx3.intave.check.combat.killaura.CivbreakHeuristic;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.check.interaction.InteractionTestSupport;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.module.CorrectionTestExtension;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.correction.CorrectionListener;
import de.jpx3.intave.module.correction.CorrectionProcessor;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.module.violation.ViolationProcessor;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.immutable.BlockChangedAckPacket;
import de.jpx3.intave.packet.contract.immutable.BlockDigPacket;
import de.jpx3.intave.packet.contract.immutable.ClientTickEndPacket;
import de.jpx3.intave.packet.contract.immutable.PlayerMovement;
import de.jpx3.intave.packet.contract.immutable.SingleBlockChangePacket;
import de.jpx3.intave.packet.contract.mutable.MutableBlockDigPacket;
import de.jpx3.intave.packet.contract.mutable.MutableUseItemOnPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.event.PacketSubscription;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.player.ItemProperties;
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.player.effect.Effect;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.BlockUpdate;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.MovingObjectPosition;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.world.permission.BlockBreakPermissionCheck;
import de.jpx3.intave.world.permission.WorldPermission;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.block.Block;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.ToIntFunction;

import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.contract.PacketType.Server.BLOCK_CHANGE;
import static de.jpx3.intave.packet.contract.PacketType.Server.RESPAWN;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setOffhandItem;
import static de.jpx3.intave.share.PlayerDigAction.*;
import static de.jpx3.intave.version.MinecraftVersions.*;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(CorrectionTestExtension.class)
final class BreakSpeedPacketTest {
  private static final BlockPosition TARGET = new BlockPosition(3, 64, -2);
  private final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
  private final Queue<Runnable> scheduled = new ArrayDeque<>();
  private final EmbeddedChannel channel = new EmbeddedChannel();
  private final MockFullBlockStaticPlane blocks = new MockFullBlockStaticPlane();
  private Binding binding;
  private int inventoryUpdates;
  private boolean loaded = true;
  private final Block block = (Block) Proxy.newProxyInstance(Block.class.getClassLoader(), new Class<?>[]{Block.class},
    (proxy, method, args) -> switch (method.getName()) {
      case "getType" -> Material.LEGACY_STONE;
      case "getData" -> (byte) 3;
      default -> throw new AssertionError(method);
    });
  private int serverStateId = 6787;
  private float blockDamage = 0.25f;
  private long nowMillis = 1_000;
  private MinecraftVersion savedVersion;
  private Object savedExecutor;
  private Object savedStateId;
  private RestartCheck restart;
  private CompletionDurationCheck completion;

  @BeforeEach
  void setUp() throws Exception {
    savedVersion = (MinecraftVersion) field(MinecraftVersion.class, "currentVersion").get(null);
    MinecraftVersion.setCurrent(VER26_3);
    Field executor = field(Synchronizer.class, "synchronizationExecutor");
    savedExecutor = executor.get(null);
    executor.set(null, (Executor) scheduled::add);
    Field stateId = field(BlockVariantNativeAccess.class, "flattenedStateId");
    savedStateId = stateId.get(null);
    stateId.set(null, (ToIntFunction<Block>) input -> {
      assertSame(block, input);
      return serverStateId;
    });
    channel.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
    channel.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
    binding = Binding.bind(channel);
    field(Binding.class, "connectionState").set(binding, PLAY);
    // Skip the plugin configuration and Bukkit scheduler used by the normal constructor.
    var parent = enabledCheck(Interaction.class);
    completion = new CompletionDurationCheck(parent, () -> nowMillis, (user, target) -> blockDamage);
    restart = new RestartCheck(parent, completion);
    linker.linkSubscriptionsIn(completion);
    linker.linkSubscriptionsIn(restart);
  }

  @AfterEach
  void tearDown() throws Exception {
    linker.disable();
    binding.close();
    channel.finishAndReleaseAll();
    field(BlockVariantNativeAccess.class, "flattenedStateId").set(null, savedStateId);
    field(Synchronizer.class, "synchronizationExecutor").set(null, savedExecutor);
    field(MinecraftVersion.class, "currentVersion").set(null, savedVersion);
  }

  @Test
  void restartCountsGuaranteedTicksAndCompletionDecaysOnAcceptedClientTicks() throws Exception {
    MinecraftVersion.setCurrent(VER1_8_0);
    User legacy = user(47);
    var finish = completion.metaOf(legacy);
    finish.balance = 1;
    for (Client type : List.of(FLYING, POSITION, LOOK, POSITION_LOOK)) movement(legacy, type, false);
    movement(legacy, LOOK, true);
    assertEquals(4, ticks(legacy));
    assertEquals(0.980, finish.balance, 1e-9);

    MinecraftVersion.setCurrent(VER26_3);
    movement(legacy, FLYING, false);
    assertEquals(5, ticks(legacy));
    User intermediate = user(767);
    var intermediateFinish = completion.metaOf(intermediate);
    intermediateFinish.balance = 1;
    movement(intermediate, VEHICLE_MOVE, false);
    movement(intermediate, POSITION, false);
    assertEquals(0, ticks(intermediate));
    assertEquals(0.995, intermediateFinish.balance, 1e-9);
  }

  @Test
  void modernCompletionDecaysOnceAtTickEndIncludingStationaryTicks() throws Exception {
    User modern = user(768);
    var finish = completion.metaOf(modern);
    finish.balance = 1;
    movement(modern, POSITION, false);
    movement(modern, LOOK, false);
    movement(modern, VEHICLE_MOVE, false);
    assertEquals(0, ticks(modern));
    assertEquals(1, finish.balance, 1e-9);
    movement(modern, CLIENT_TICK_END, false);
    assertEquals(1, ticks(modern));
    assertEquals(0.995, finish.balance, 1e-9);
    movement(modern, CLIENT_TICK_END, true);
    assertEquals(1, ticks(modern));
    assertEquals(0.995, finish.balance, 1e-9);
    movement(modern, CLIENT_TICK_END, false);
    assertEquals(0.990, finish.balance, 1e-9);
  }

  @Test
  void bothChecksTrackTheDigAndOnlyScoreTheFirstStartAtTheSamePosition() throws Exception {
    User user = user(777);
    var start = restart.metaOf(user);
    var finish = completion.metaOf(user);
    dig(user, START_DESTROY_BLOCK, true);
    assertFalse(finish.breakProcess);
    assertEquals(0, field(start.getClass(), "blockBreakStartVL").getDouble(start));
    dig(user, START_DESTROY_BLOCK, false);
    dig(user, START_DESTROY_BLOCK, false);
    assertEquals(6, field(start.getClass(), "blockBreakStartVL").getDouble(start));
    assertEquals(TARGET, finish.targetBlockPosition);
    dig(user, DROP_ITEM, false);
    assertTrue(finish.breakProcess);
    dig(user, ABORT_DESTROY_BLOCK, false);
    assertFalse(finish.breakProcess);
    assertNull(finish.targetBlockPosition);
    assertNull(field(start.getClass(), "targetBlockPosition").get(start));
  }

  @Test
  void clickingTheNextChestEarlyStillPaysTheFullMiningDelay() throws Exception {
    // MiningRestartGameTest selected the axe at tick zero after 22 idle ticks.
    // Each group of four offsets starts and finishes two adjacent chests.
    int[] digs = {9, 18, 19, 33, 71, 85, 86, 100, 138, 152, 153, 167,
      205, 219, 220, 234, 272, 286, 287, 301, 339, 353, 354, 368};
    blockDamage = 8f / 2.5f / 30f; // Diamond axe on a chest, ten damage ticks.
    for (int protocol : new int[]{47, 774, 777}) {
      User user = miningUser(protocol);
      int next = 0;
      for (int tick = -22; tick < 397; tick++) {
        if (next < digs.length && tick == digs[next]) {
          var target = next % 4 < 2 ? TARGET : TARGET.offset(Direction.SOUTH);
          var digType = next % 2 == 0 ? START_DESTROY_BLOCK : STOP_DESTROY_BLOCK;
          assertFalse(dig(user, digType, target, false).isCancelled());
          if (digType == STOP_DESTROY_BLOCK) assertEquals(0, restartBalance(user), "tick " + tick);
          next++;
        }
        miningTick(user);
      }
      assertEquals(digs.length, next);
      assertTrue(scheduled.isEmpty());
    }
  }

  @Test
  void delayedDeepslateBreaksKeepTheTimeSpentWaitingForDelivery() throws Exception {
    // MiningDelayGameTest selected the pickaxe at tick zero after 22 idle ticks.
    // START/STOP offsets count client ticks. Delivery gaps and durations are in milliseconds.
    int[] starts = {11, 54, 102, 150, 198};
    int[] stops = {22, 70, 118, 166, 214};
    int[] gaps = {48, 489, 489, 489, 490};
    int[] durations = {550, 356, 363, 363, 363};
    blockDamage = 8f / 3f / 30f; // Diamond pickaxe on deepslate, twelve damage ticks.
    for (int protocol : new int[]{774, 777}) {
      User user = miningUser(protocol);
      int round = 0;
      long started = 0;
      long nextTick = nowMillis;
      for (int tick = -22; tick < 235; tick++) {
        nextTick += 50;
        if (round < starts.length && tick == starts[round]) {
          nowMillis += gaps[round];
          started = nowMillis;
          assertFalse(dig(user, START_DESTROY_BLOCK, false).isCancelled());
        } else if (round < stops.length && tick == stops[round]) {
          nowMillis = started + durations[round];
          assertFalse(dig(user, STOP_DESTROY_BLOCK, false).isCancelled());
          assertEquals(0, completion.metaOf(user).balance, "round " + round);
          round++;
        } else {
          // Tick ends queued during the stall are delivered together after START.
          nowMillis = Math.max(nowMillis, nextTick);
        }
        movement(user, CLIENT_TICK_END, false);
      }
      assertEquals(starts.length, round);
    }
  }

  @Test
  void delayedTickBeforeTheMiningStartStillExplainsTheShortDelivery() throws Exception {
    blockDamage = 8f / 3f / 30f; // A diamond pickaxe needs twelve damage ticks on deepslate.
    for (int protocol : new int[]{774, 777}) {
      // QueuedMiningGameTest: the first packet released from the backlog is a tick end.
      assertEquals(0, queuedMiningBalance(protocol, 530, 1, 16, 372));
      assertEquals(0, queuedMiningBalance(protocol, 290, 2, 11, 360));
      assertEquals(1, queuedMiningBalance(protocol, 289, 2, 11, 360), "one millisecond short");
      assertEquals(1, queuedMiningBalance(protocol, 530, 1, 10, 372), "one damage tick short");
      assertEquals(1, queuedMiningBalance(protocol, 480, 9, 11, 360), "backlog spent before START");
    }
  }

  @Test
  void miningUsesTheDelayRemainingAtStartBeforeApplyingTheCatchUpLimit() throws Exception {
    blockDamage = 8f / 3f / 30f; // Twelve damage ticks on deepslate.
    for (int protocol : new int[]{774, 777}) {
      // BacklogMiningGameTest: eight tick ends precede START in the same delivery.
      // The next block takes five restart ticks and eleven more intervals until STOP.
      assertEquals(0, queuedMiningBalance(protocol, 910, 8, 16, 340));
      assertEquals(0, queuedMiningBalance(protocol, 610, 8, 16, 340));
      assertEquals(1, queuedMiningBalance(protocol, 609, 8, 16, 340), "one millisecond short");
      assertEquals(1, queuedMiningBalance(protocol, 910, 8, 10, 340), "one damage tick short");
      assertEquals(1, queuedMiningBalance(protocol, 1500, 10, 16, 340), "too many queued ticks");
    }
  }

  private double queuedMiningBalance(int protocol, int gap, int queuedTicks, int breakTicks, int duration) throws Exception {
    User user = miningUser(protocol);
    for (int i = 0; i < 10; i++) miningTick(user);
    nowMillis += gap;
    for (int i = 0; i < queuedTicks; i++) movement(user, CLIENT_TICK_END, false);
    dig(user, START_DESTROY_BLOCK, false);
    long start = nowMillis;
    for (int i = 0; i < breakTicks; i++) {
      nowMillis = start + Math.max(0, duration - (breakTicks - i) * 50);
      movement(user, CLIENT_TICK_END, false);
    }
    nowMillis = start + duration;
    dig(user, STOP_DESTROY_BLOCK, false);
    return completion.metaOf(user).balance;
  }

  @Test
  void aSettledTickOrAnAbortedBreakCannotFundAnotherStart() throws Exception {
    blockDamage = 8f / 3f / 30f;
    for (boolean abort : new boolean[]{false, true}) {
      User user = miningUser(777);
      for (int i = 0; i < 10; i++) miningTick(user);
      nowMillis += 530;
      movement(user, CLIENT_TICK_END, false);
      if (abort) {
        dig(user, START_DESTROY_BLOCK, false);
        dig(user, ABORT_DESTROY_BLOCK, false);
      } else {
        miningTick(user);
      }
      dig(user, START_DESTROY_BLOCK, false);
      for (int i = 0; i < 11; i++) movement(user, CLIENT_TICK_END, false);
      nowMillis += 372;
      dig(user, STOP_DESTROY_BLOCK, false);
      assertEquals(1, completion.metaOf(user).balance);
    }
  }

  @Test
  void aSlightlyFastClockCannotCarryAnOldStallIntoLaterMining() throws Exception {
    blockDamage = 8f / 3f / 30f;
    User user = miningUser(777);
    miningTick(user);
    nowMillis += 530;
    movement(user, CLIENT_TICK_END, false);
    for (int i = 0; i < 10; i++) {
      nowMillis += 49;
      movement(user, CLIENT_TICK_END, false);
    }
    dig(user, START_DESTROY_BLOCK, false);
    for (int i = 0; i < 11; i++) movement(user, CLIENT_TICK_END, false);
    nowMillis += 372;
    dig(user, STOP_DESTROY_BLOCK, false);
    assertEquals(1, completion.metaOf(user).balance);
  }

  @Test
  void aDeliveryGapAndEnoughDamageTicksAreBothRequired() throws Exception {
    blockDamage = 8f / 3f / 30f;
    for (int protocol : new int[]{774, 777}) {
      assertEquals(1, completionBalance(protocol, 490, 10, TARGET), "one damage tick short");
      assertEquals(1, completionBalance(protocol, 50, 11, TARGET), "no preceding delay");
      assertEquals(1, completionBalance(protocol, 490, 11, TARGET.up()), "different block");
      // 360 ms plus the gap in excess of 50 ms must still satisfy the 100 ms tolerance.
      assertEquals(1, completionBalance(protocol, 189, 11, TARGET));
      assertEquals(0, completionBalance(protocol, 190, 11, TARGET));
    }
    assertEquals(1, completionBalance(767, 490, 11, TARGET), "stationary ticks can be omitted");
  }

  @Test
  void delayedLegacyStoneBreaksCountEveryAcceptedFlyingPacket() throws Exception {
    // 1.8.9 clickBlock and onPlayerDamageBlock run before onUpdateWalkingPlayer.
    // A diamond pickaxe breaks stone on tick six, before the final movement packet.
    blockDamage = 8f / 1.5f / 30f;
    try (var ignored = offlineViolations()) {
      User user = miningUser(47);
      for (int round = 0; round < 4; round++) {
        for (int i = 0; i < 10; i++) {
          miningTick(user);
        }
        // Deliver the first four ticks together, sometimes with an idle tick before START.
        long start = nowMillis;
        nowMillis += 200;
        int idleTicks = round % 2;
        if (idleTicks > 0) {
          movement(user, POSITION, false);
        }
        dig(user, START_DESTROY_BLOCK, false);
        for (int tick = 1; tick <= 5; tick++) {
          nowMillis = Math.max(nowMillis, start + (idleTicks + tick) * 50L);
          movement(user, FLYING, false);
        }
        nowMillis += 50;
        assertFalse(dig(user, STOP_DESTROY_BLOCK, false).isCancelled());
        movement(user, FLYING, false);
      }
      assertEquals(0, completion.metaOf(user).balance);
    }
  }

  @Test
  void predictionRequiresProgressOnTheSameTargetAndCannotReuseAStop() throws Exception {
    blockDamage = 0.25f;
    for (int protocol : new int[]{47, 767, 777}) {
      User user = miningUser(protocol);
      dig(user, START_DESTROY_BLOCK, false);
      for (int tick = 0; tick < 3; tick++) {
        miningTick(user);
      }
      dig(user, STOP_DESTROY_BLOCK, TARGET.up(), false);
      assertFalse(completion.completedBreak(user, TARGET.up()));
      assertFalse(completion.completedBreak(user, TARGET));

      dig(user, START_DESTROY_BLOCK, false);
      nowMillis += 150;
      dig(user, STOP_DESTROY_BLOCK, false);
      assertEquals(protocol == 767, completion.completedBreak(user, TARGET), "only omitted idle ticks can count here");
      dig(user, STOP_DESTROY_BLOCK, false);
      assertFalse(completion.completedBreak(user, TARGET));
    }
  }

  @Test
  void onlyGuaranteedTicksCanProveAnEarlyStopWithinTheClockTolerance() throws Exception {
    // Both breaks take 360 ms to arrive. STOP accounts for the eighth damage tick only after seven tick ends.
    blockDamage = 0.125f;
    for (int protocol : new int[]{47, 774, 777}) {
      assertEquals(0, completionBalance(protocol, 50, 7, TARGET), "on time");
      assertEquals(1, completionBalance(protocol, 50, 6, TARGET), "one damage tick short");
      assertEquals(0, completionBalance(protocol, 50, 6, TARGET.up()), "unrelated target");
    }
    assertEquals(0, completionBalance(767, 50, 6, TARGET), "idle ticks can be omitted");
  }

  @Test
  void cancelledTickMakesOnlyTheCurrentBreakUncertain() throws Exception {
    blockDamage = 0.25f;
    for (int protocol : new int[]{47, 777}) {
      User user = miningUser(protocol);
      for (boolean filtered : new boolean[]{true, false}) {
        for (int tick = 0; tick < 6; tick++) {
          miningTick(user);
        }
        dig(user, START_DESTROY_BLOCK, false);
        miningTick(user);
        miningTick(user);
        if (filtered) {
          nowMillis += 50;
          movement(user, protocol == 47 ? FLYING : CLIENT_TICK_END, true);
        }
        assertFalse(dig(user, STOP_DESTROY_BLOCK, false).isCancelled());
        assertEquals(filtered ? 0 : 1, completion.metaOf(user).balance);
      }
    }
  }

  @Test
  void repeatedOneTickEarlyStopsTriggerASingleBlockCorrection() throws Exception {
    blockDamage = 8f / 1.5f / 30f;
    try (var ignored = offlineViolations()) {
      for (int protocol : new int[]{47, 777}) {
        User user = miningUser(protocol);
        for (int round = 1; round <= 4; round++) {
          for (int tick = 0; tick < 6; tick++) {
            miningTick(user);
          }
          assertFalse(dig(user, START_DESTROY_BLOCK, false).isCancelled());
          for (int tick = 0; tick < 4; tick++) {
            miningTick(user);
          }
          assertEquals(round == 4, dig(user, STOP_DESTROY_BLOCK, false).isCancelled(), "round " + round);
          assertFalse(completion.metaOf(user).breakProcess);
          assertEquals(0, restartBalance(user));
        }
        assertEquals(1, scheduled.size());
        scheduled.remove().run();
        assertCorrection(protocol, protocol == 47 ? (1 << 4) | 3 : serverStateId);
      }
    }
  }

  @Test
  void legacyMiningStillNeedsTheGapAndEnoughTicksForTheSameBlock() throws Exception {
    blockDamage = 8f / 3f / 30f; // Twelve ticks for iron ore.
    assertEquals(0, completionBalance(47, 190, 11, TARGET));
    assertEquals(1, completionBalance(47, 189, 11, TARGET));
    assertEquals(1, completionBalance(47, 490, 10, TARGET));
    assertEquals(1, completionBalance(47, 490, 11, TARGET.up()));
    assertEquals(1, completionBalance(47, 50, 11, TARGET));
    blockDamage = 0.05f;
    assertEquals(1, completionBalance(47, 5_000, 19, TARGET), "ten-tick catch-up limit");
  }

  @Test
  void legacyMiningReadsEquipmentEnchantmentsAndModernMiningReadsAcknowledgedAttributes() throws Exception {
    blocks.horizontalFill(TARGET.getY());
    User legacy = user(765);
    var pick = new de.jpx3.intave.item.ItemStack(MinecraftKey.withDefaultNamespace("diamond_pickaxe"), 1, 765);
    pick.setEnchantments(ItemEnchantments.of(Map.of(MinecraftKey.withDefaultNamespace("efficiency"), 3)));
    var equipment = new HashMap<Integer, de.jpx3.intave.item.ItemStack>();
    equipment.put(36, pick);
    for (int slot = 5; slot <= 8; slot++) equipment.put(slot, null);
    var inventory = legacy.meta().inventory().playerInventory();
    inventory.update(765, 0, false, equipment, false, null).run();
    legacy.meta().movement().setEyesInWater(true);
    assertEquals(18f / 5f / 1.5f / 30f, MiningSpeed.damage(legacy, TARGET), 1e-6f);
    var helmet = new de.jpx3.intave.item.ItemStack(MinecraftKey.withDefaultNamespace("iron_helmet"), 1, 765);
    helmet.setEnchantments(ItemEnchantments.of(Map.of(MinecraftKey.withDefaultNamespace("aqua_affinity"), 1)));
    inventory.update(765, 0, false, Map.of(5, helmet), false, null).run();
    assertEquals(18f / 1.5f / 30f, MiningSpeed.damage(legacy, TARGET), 1e-6f);

    User modern = user(777);
    setHotbarItem(modern, 0, "diamond_pickaxe");
    modern.meta().movement().setEyesInWater(true);
    var abilities = modern.meta().abilities();
    abilities.modifyBaseValue(AttributeType.MINING_EFFICIENCY, 4);
    abilities.modifyBaseValue(AttributeType.BLOCK_BREAK_SPEED, 2);
    abilities.modifyBaseValue(AttributeType.SUBMERGED_MINING_SPEED, 0.5);
    abilities.potions().put(MinecraftKey.withDefaultNamespace("haste"), new Effect(0, 100, false, 0));
    abilities.potions().put(MinecraftKey.withDefaultNamespace("conduit_power"), new Effect(2, 100, false, 0));
    assertEquals(12f * 1.6f / 1.5f / 30f, MiningSpeed.damage(modern, TARGET), 1e-6f);
    setHotbarItem(modern, 0, null);
    assertEquals(1.6f / 1.5f / 100f, MiningSpeed.damage(modern, TARGET), 1e-6f);
  }

  @Test
  void jumpTickStillUsesGroundedMiningSpeed() throws Exception {
    blocks.horizontalFill(TARGET.getY());
    var mining = new CompletionDurationCheck(completion.parentCheck(), () -> nowMillis, MiningSpeed::damage);
    for (int protocol : new int[]{774, 777}) {
      for (int airborneTicks : new int[]{9, 8}) {
        User user = miningUser(protocol);
        setHotbarItem(user, 0, "diamond_pickaxe");
        var movement = user.meta().movement();
        var event = new TestCancellable();
        movement.setOnGround(true);
        mining.receiveBlockAction(user, event, START_DESTROY_BLOCK, TARGET);
        // Four grounded hits and nine airborne hits break stone. Eight airborne hits fall just short.
        for (int tick = 0; tick < 4 + airborneTicks - 1; tick++) {
          if (tick >= 3) {
            mining.observeTick(user, WirePackets.createPlayPacket(POSITION, protocol));
            movement.setOnGround(false);
          }
          nowMillis += 50;
          ClientTickEndPacket end = WirePackets.createPlayPacket(CLIENT_TICK_END, protocol);
          mining.observeTick(user, end);
          mining.tickUpdate(user, end);
        }
        int required = mining.receiveBlockAction(user, event, STOP_DESTROY_BLOCK, TARGET);
        assertEquals(13, required);
        assertEquals(airborneTicks == 9 ? 0 : 1, mining.metaOf(user).balance);
      }
    }
  }

  @Test
  void legacyLandingDoesNotGrantGroundedDamageBeforeTouchdown() throws Exception {
    User user = miningUser(47);
    setHotbarItem(user, 0, "diamond_pickaxe");
    blocks.horizontalFill(TARGET.getY());
    var mining = new CompletionDurationCheck(completion.parentCheck(), () -> nowMillis, MiningSpeed::damage);
    var event = new TestCancellable();
    var movement = user.meta().movement();
    movement.setOnGround(false);
    mining.receiveBlockAction(user, event, START_DESTROY_BLOCK, TARGET);
    for (int tick = 0; tick < 7; tick++) {
      PlayerMovement packet = WirePackets.createPlayPacket(POSITION, 47);
      mining.observeTick(user, packet);
      movement.setOnGround(tick >= 3);
      nowMillis += 50;
      mining.tickUpdate(user, packet);
    }
    // STOP on tick eight is early. The first four ticks, including the landing, were airborne.
    assertEquals(9, mining.receiveBlockAction(user, event, STOP_DESTROY_BLOCK, TARGET));
    assertEquals(1, mining.metaOf(user).balance);
  }

  @Test
  void surfacingMidBreakKeepsTheDamageEarnedUnderwater() throws Exception {
    User user = miningUser(777);
    setHotbarItem(user, 0, "diamond_pickaxe");
    blocks.horizontalFill(TARGET.getY());
    var mining = new CompletionDurationCheck(completion.parentCheck(), () -> nowMillis, MiningSpeed::damage);
    var event = new TestCancellable();
    var movement = user.meta().movement();
    movement.setEyesInWater(true);
    assertEquals(8f * 0.2f / 1.5f / 30f, MiningSpeed.damage(user, TARGET), 1e-6f);
    mining.receiveBlockAction(user, event, START_DESTROY_BLOCK, TARGET);
    for (int tick = 0; tick < 5; tick++) {
      nowMillis += 50;
      mining.tickUpdate(user, WirePackets.createPlayPacket(CLIENT_TICK_END, 777));
    }
    movement.setEyesInWater(false);
    assertEquals(8f / 1.5f / 30f, MiningSpeed.damage(user, TARGET), 1e-6f);
    assertEquals(10, mining.receiveBlockAction(user, event, STOP_DESTROY_BLOCK, TARGET));
    movement.setOnGround(false);
    assertEquals(8f / 5f / 1.5f / 30f, MiningSpeed.damage(user, TARGET), 1e-6f);
    assertTrue(user.player().isOnGround());
  }

  @Test
  void expiringHasteOnlySpeedsUpTicksBeforeRemoval() throws Exception {
    // HasteExpiryGameTest on 26.3 sent START at tick 13 and STOP at tick 65.
    assertEquals(0, hasteBalance(32, 52, TARGET));
    assertEquals(0, hasteBalance(31, 53, TARGET));
    assertEquals(1, hasteBalance(20, 53, TARGET), "too few fast ticks");
    assertEquals(1, hasteBalance(31, 53, TARGET.up()), "different block");
    assertEquals(1, hasteBalance(0, 53, TARGET), "ordinary mining");
  }

  private double hasteBalance(int boostedTicks, int ticks, BlockPosition stop) throws Exception {
    User user = miningUser(777);
    for (int i = 0; i < 10; i++) miningTick(user);
    var effects = user.meta().abilities().potions();
    var haste = MinecraftKey.withDefaultNamespace("haste");
    if (boostedTicks > 0) effects.put(haste, new Effect(4, boostedTicks, false, user.meta().movement().currentTick()));
    // Diamond pickaxe on an ender chest with Haste V expiring during one held attack.
    blockDamage = (boostedTicks > 0 ? 16f : 8f) / 22.5f / 30f;
    dig(user, START_DESTROY_BLOCK, false);
    for (int i = 0; i < boostedTicks; i++) miningTick(user);
    effects.remove(haste);
    blockDamage = 8f / 22.5f / 30f;
    for (int i = boostedTicks; i < ticks; i++) miningTick(user);
    dig(user, STOP_DESTROY_BLOCK, stop, false);
    return completion.metaOf(user).balance;
  }

  @Test
  void aLongPauseCannotPayForMoreThanTenTicksOfMining() throws Exception {
    blockDamage = 0.05f; // Twenty damage ticks. Even with catch-up, 360 + 500 ms is too short.
    assertEquals(1, completionBalance(777, 5_000, 19, TARGET));
    assertEquals(1, queuedMiningBalance(777, 5_000, 8, 19, 360));
  }

  private double completionBalance(int protocol, int gapMillis, int ticks, BlockPosition stop) throws Exception {
    User user = miningUser(protocol);
    for (int i = 0; i < 10; i++) miningTick(user);
    nowMillis += gapMillis;
    dig(user, START_DESTROY_BLOCK, false);
    for (int i = 0; i < ticks; i++) {
      movement(user, user.meta().protocol().sendsClientTickEnd() ? CLIENT_TICK_END : FLYING, false);
    }
    nowMillis += 360;
    dig(user, STOP_DESTROY_BLOCK, stop, false);
    return completion.metaOf(user).balance;
  }

  @Test
  void onlyTheUnpaidPartOfTheDelayOnAMatchingBreakCounts() throws Exception {
    User user = user(777);
    for (int i = 0; i < 8; i++) miningTick(user);
    dig(user, START_DESTROY_BLOCK, false);
    for (int i = 0; i < 3; i++) miningTick(user);
    dig(user, STOP_DESTROY_BLOCK, false);

    miningTick(user);
    dig(user, START_DESTROY_BLOCK, false);
    dig(user, ABORT_DESTROY_BLOCK, false);
    dig(user, STOP_DESTROY_BLOCK, false);
    assertEquals(0, restartBalance(user));

    miningTick(user);
    dig(user, START_DESTROY_BLOCK, false);
    for (int i = 0; i < 3; i++) miningTick(user);
    dig(user, STOP_DESTROY_BLOCK, TARGET.up(), false);
    assertEquals(0, restartBalance(user));

    miningTick(user);
    dig(user, START_DESTROY_BLOCK, false);
    assertEquals(0, restartBalance(user));
    // STOP at tick 8 instead of 9 for a four-tick block. Only one tick was saved.
    for (int i = 0; i < 7; i++) miningTick(user);
    dig(user, STOP_DESTROY_BLOCK, false);
    assertEquals(1, restartBalance(user));
  }

  @Test
  void skippingTheDelayBetweenCompletedBreaksStillTriggersACorrection() throws Exception {
    try (var ignored = offlineViolations()) {
      for (int protocol : new int[]{47, 774, 777}) {
        User user = miningUser(protocol);
        for (int i = 0; i < 8; i++) miningTick(user);
        dig(user, START_DESTROY_BLOCK, false);
        for (int tick = 0; tick < 3; tick++) miningTick(user);
        dig(user, STOP_DESTROY_BLOCK, false);
        for (int i = 1; i <= 5; i++) {
          miningTick(user);
          assertFalse(dig(user, START_DESTROY_BLOCK, false).isCancelled());
          // Four damage ticks including the start tick, with no delay from the previous break.
          for (int tick = 0; tick < 3; tick++) miningTick(user);
          assertEquals(i == 5, dig(user, STOP_DESTROY_BLOCK, false).isCancelled());
          assertEquals(i * 5, restartBalance(user));
        }
        assertEquals(1, scheduled.size());
        scheduled.remove().run();
        assertCorrection(protocol, protocol == 47 ? (1 << 4) | 3 : serverStateId);
      }
    }
  }

  private User miningUser(int protocol) throws Exception {
    MinecraftVersion.setCurrent(switch (protocol) {
      case 47 -> VER1_8_0;
      case 758 -> VER1_18_2;
      case 759 -> VER1_19;
      case 767 -> VER1_21_1;
      case 774 -> new MinecraftVersion("1.21.11");
      case 777 -> VER26_3;
      case 779 -> VER26_4_1;
      default -> throw new AssertionError(protocol);
    });
    return user(protocol);
  }

  private void miningTick(User user) {
    nowMillis += 50;
    movement(user, user.meta().protocol().sendsClientTickEnd() ? CLIENT_TICK_END : POSITION, false);
  }

  private double restartBalance(User user) throws Exception {
    var start = restart.metaOf(user);
    return field(start.getClass(), "blockBreakStartVL").getDouble(start);
  }

  @Test
  void cancelledStopRefreshesLegacyBlockMetadataOnce() throws Exception {
    MinecraftVersion.setCurrent(VER1_8_0);
    User user = user(47);
    cancelStop(user);
    assertCorrection(47, (1 << 4) | 3);
    assertFalse(dig(user, STOP_DESTROY_BLOCK, false).isCancelled());
    assertTrue(scheduled.isEmpty());
  }

  @Test
  void cancelledStopRefreshesModernBlockDataOnlyInALoadedChunk() throws Exception {
    User user = user(777);
    cancelStop(user);
    assertCorrection(777, 6787);
    loaded = false;
    cancelStop(user);
    assertNull(channel.readOutbound());
    assertEquals(2, inventoryUpdates);
  }

  @Test
  void modernCorrectionDoesNotSendServerStateIdsToALegacyClient() throws Exception {
    MinecraftVersion.setCurrent(new MinecraftVersion("1.21.11"));
    User user = user(47);
    List<Integer> observed = new ArrayList<>();
    PacketSubscription listener = PacketEventBus.addListener(
      event -> observed.add(((SingleBlockChangePacket) event.packet()).blockUpdate().stateId()), BLOCK_CHANGE);
    try {
      cancelStop(user);
      assertTrue(observed.isEmpty());
      assertNull(channel.readOutbound());
      assertEquals(1, inventoryUpdates);
    } finally {
      PacketEventBus.removeListener(listener);
    }
  }

  @Test
  void legacyCorrectionDoesNotSendMetadataToAModernClient() throws Exception {
    MinecraftVersion.setCurrent(VER1_8_0);
    cancelStop(user(777));
    assertNull(channel.readOutbound());
    assertEquals(1, inventoryUpdates);
  }

  @Test
  void matchingNumericIdsInDifferentProtocolsStillOnlyRefreshTheInventory() throws Exception {
    serverStateId = 1;
    cancelStop(user(774));
    assertEquals(1, inventoryUpdates);
    assertNull(channel.readOutbound());
  }

  @Test
  void raytraceRefreshesTheTargetAndItsSixNeighborsOnMatchingProtocols() throws Exception {
    User user = miningUser(777);
    var method = Interaction.class.getDeclaredMethod("refreshBlocksAround", User.class, Location.class);
    method.setAccessible(true);
    method.invoke(enabledCheck(Interaction.class), user, TARGET.toLocation(user.player().getWorld()));
    assertNull(channel.readOutbound());
    scheduled.remove().run();
    assertEquals(1, inventoryUpdates);
    var expected = new ArrayList<BlockPosition>();
    expected.add(TARGET);
    for (Direction face : Direction.values()) expected.add(TARGET.offset(face));
    for (BlockPosition position : expected) {
      ByteBuf bytes = channel.readOutbound();
      assertNotNull(bytes);
      try {
        SingleBlockChangePacket change = WirePackets.decodePacket(CLIENTBOUND, PLAY, 777, bytes);
        assertEquals(position, change.blockPosition());
        assertEquals(serverStateId, change.blockUpdate().stateId());
      } finally {
        bytes.release();
      }
    }
    assertNull(channel.readOutbound());
  }

  @Test
  void creativeSwordBreakIsStoppedBeforeTheRaytraceQueue() throws Exception {
    linkInteraction();
    User user = user(777);
    user.meta().abilities().setGameMode(GameMode.CREATIVE);
    setHotbarItem(user, 0, "diamond_sword");
    var meta = (Interaction.InteractionMeta) user.checkMetadata(Interaction.InteractionMeta.class);
    assertTrue(dig(user, START_DESTROY_BLOCK, false).isCancelled());
    assertFalse(meta.isBreakingBlock);
    assertTrue(pendingInteractions(meta).isEmpty());
    assertFalse(dig(user, DROP_ITEM, false).isCancelled());
  }

  @Test
  void creativeBreakIgnoresBukkitSwordAndUnconfirmedPacketSword() throws Exception {
    var checks = new InteractionTestSupport();
    User user = user(777);
    user.meta().abilities().setGameMode(GameMode.CREATIVE);
    user.player().getInventory().setItem(0, new ItemStack(Material.DIAMOND_SWORD));
    blocks.horizontalFill(TARGET.getY());
    var meta = (Interaction.InteractionMeta) user.checkMetadata(Interaction.InteractionMeta.class);
    MutableBlockDigPacket packet = WirePackets.createPlayPacket(BLOCK_DIG, 777);
    packet.setAction(START_DESTROY_BLOCK);
    packet.setBlockPosition(TARGET);
    var event = new TestCancellable();
    setHotbarItem(user, 0, "diamond_pickaxe");
    var dig = checks.breaking.prepare(user, event, packet, meta);
    assertNotNull(dig);
    assertEquals(Material.DIAMOND_PICKAXE, dig.itemTypeInHand());
    assertFalse(event.isCancelled());

    setHotbarItem(user, 0, "diamond_sword");
    var update = user.meta().inventory().playerInventory().updateHandEquipment(PlayerHand.MAIN_HAND, null);
    assertNotNull(checks.breaking.prepare(user, event, packet, meta));
    assertFalse(event.isCancelled());
    assertTrue(update.getAsBoolean());
    assertEquals(Material.AIR, checks.breaking.prepare(user, event, packet, meta).itemTypeInHand());
  }

  @Test
  void modernSlabPlacementKeepsTheSideHitHeightForPrediction() throws Exception {
    var checks = new InteractionTestSupport();
    User user = user(776);
    user.meta().protocol().setProtocolVersion(776);
    blocks.horizontalFill(TARGET.getY());
    user.meta().abilities().setGameMode(GameMode.ADVENTURE);
    setHotbarItem(user, 0, "oak_slab");
    var meta = (Interaction.InteractionMeta) user.checkMetadata(Interaction.InteractionMeta.class);
    var packet = placementPacket(776);
    packet.setDirection(Direction.NORTH);
    // On a 26.2 client bridging on 1.8.8, losing the upper hit predicted a fall instead of a jump.
    for (float height : new float[]{0.75F, 0.5F, 0.25F}) {
      packet.setHitPosition(new RawVector3d(0.5, height, 0));
      var placement = checks.placement.prepare(user, new TestCancellable(), packet, meta);
      assertEquals(Material.OAK_SLAB, placement.itemTypeInHand());
      assertEquals(height, placement.facingY());
    }
  }

  @Test
  void placementRoutesTheRequestedHandEvenAfterTheSlotChanges() throws Exception {
    var checks = new InteractionTestSupport();
    User user = user(777);
    blocks.horizontalFill(TARGET.getY());
    user.meta().abilities().setGameMode(GameMode.ADVENTURE);
    setHotbarItem(user, 0, "shield");
    setOffhandItem(user, null);
    var meta = (Interaction.InteractionMeta) user.checkMetadata(Interaction.InteractionMeta.class);
    var packet = placementPacket(777);
    packet.setHand(PlayerHand.OFF_HAND);
    var empty = checks.placement.prepare(user, new TestCancellable(), packet, meta);
    assertEquals(Material.AIR, empty.itemTypeInHand());
    assertFalse(empty.immediateItemUse());

    setHotbarItem(user, 0, null);
    setOffhandItem(user, "shield");
    var shield = checks.placement.prepare(user, new TestCancellable(), packet, meta);
    setOffhandItem(user, "potion");
    user.meta().inventory().playerInventory().setCooldown(MinecraftKey.withDefaultNamespace("shield"), 10);
    assertEquals(Material.SHIELD, shield.itemTypeInHand());
    assertTrue(shield.immediateItemUse());

    var potion = checks.placement.prepare(user, new TestCancellable(), packet, meta);
    assertEquals(Material.POTION, potion.itemTypeInHand());
    assertFalse(potion.immediateItemUse());

    setOffhandItem(user, "shield");
    var coolingDown = checks.placement.prepare(user, new TestCancellable(), packet, meta);
    assertFalse(coolingDown.immediateItemUse());
  }

  @Test
  void aPendingCountUpdateKeepsThePlacementItemButAReplacementDoesNot() throws Exception {
    var checks = new InteractionTestSupport();
    User user = user(777);
    blocks.horizontalFill(TARGET.getY());
    user.meta().abilities().setGameMode(GameMode.ADVENTURE);
    var items = user.meta().inventory().playerInventory();
    var dirt = new de.jpx3.intave.item.ItemStack(MinecraftKey.withDefaultNamespace("dirt"), 8, 777);
    items.update(777, 0, false, Map.of(45, dirt), false, null).run();
    var meta = (Interaction.InteractionMeta) user.checkMetadata(Interaction.InteractionMeta.class);
    var packet = placementPacket(777);
    packet.setHand(PlayerHand.OFF_HAND);
    var decrement = items.update(777, 0, false, Map.of(45, dirt.copyWithAmount(7)), false, null);
    var original = checks.placement.prepare(user, new TestCancellable(), packet, meta);
    assertEquals(Material.DIRT, original.itemTypeInHand());
    decrement.run();
    assertEquals(8, original.itemAmount());
    assertEquals(7, checks.placement.prepare(user, new TestCancellable(), packet, meta).itemAmount());

    var clear = items.updateHandEquipment(PlayerHand.OFF_HAND, null);
    var restore = items.updateHandEquipment(PlayerHand.OFF_HAND, dirt);
    assertEquals(Material.AIR, checks.placement.prepare(user, new TestCancellable(), packet, meta).itemTypeInHand());
    assertTrue(clear.getAsBoolean());
    assertTrue(restore.getAsBoolean());
    assertEquals(Material.DIRT, checks.placement.prepare(user, new TestCancellable(), packet, meta).itemTypeInHand());
  }

  @Test
  void raytraceMissesKeepTheirActionSpecificScoresOnTheSharedThreshold() throws Exception {
    var checks = new InteractionTestSupport();
    User user = user(777);
    blocks.horizontalFill(TARGET.getY());
    var world = user.player().getWorld();
    var hit = new MovingObjectPosition(3, 65, -2, Direction.UP, TARGET.up());
    var digging = new BlockInteraction(0, null, world, user.player(), TARGET, Direction.UP.getIndex(),
      InteractionType.BREAK, Material.AIR, null, PlayerHand.MAIN_HAND, STOP_DESTROY_BLOCK, 0, 0, 0, 83);
    var miss = new RaytraceEvaluation(digging, hit);
    assertEquals(TARGET, miss.targetBlock());
    assertEquals(TARGET.up(), miss.raycastBlock());
    assertTrue(miss.positionMismatch());
    var air = new RaytraceEvaluation(digging, null);
    assertTrue(air.hitMiss());
    assertEquals(BlockPosition.ORIGIN, air.raycastBlock());
    var slowBreak = checks.breaking.violationForMiss(user, miss, false, "stone", "dirt").build();
    assertEquals(20, slowBreak.addedViolationPoints());
    assertEquals("thresholds", slowBreak.threshold());
    assertEquals("stone block, but looking at dirt block", slowBreak.details());
    equipInstantMiningTool(user);
    assertEquals(5, checks.breaking.violationForMiss(user, miss, false, "stone", "dirt").build().addedViolationPoints());

    var place = placement(user, placementPacket(777));
    var placeMiss = new RaytraceEvaluation(place, hit);
    var placement = checks.placement.violationForMiss(user, placeMiss, false, "dirt block on stone block", "dirt").build();
    assertEquals(2.5, placement.addedViolationPoints());
    assertEquals("thresholds", placement.threshold());
    assertEquals("dirt block on stone block, looking at dirt block", placement.details());
  }

  @Test
  void breakingWhileUsingCancelsBeforeMiningAndCorrectsOnlyTheRejectedPrediction() throws Exception {
    Interaction check = linkInteraction();
    linker.linkSubscriptionsIn(new MultiActions(check));
    ItemProperties.setup();
    try (var ignored = offlineViolations()) {
      serverStateId = 1; // Stone has the same state id on all flattened protocols.
      for (int protocol : new int[]{47, 758, 759, 777, 779}) {
        User user = miningUser(protocol);
        setHotbarItem(user, 0, "golden_apple");
        var inventory = user.meta().inventory();
        var meta = (Interaction.InteractionMeta) user.checkMetadata(Interaction.InteractionMeta.class);
        for (var action : List.of(START_DESTROY_BLOCK, STOP_DESTROY_BLOCK)) {
          assertTrue(inventory.activateHandIfUsable(PlayerHand.MAIN_HAND));
          meta.isBreakingBlock = user.meta().attack().inBreakProcess = action == STOP_DESTROY_BLOCK;
          MutableBlockDigPacket dig = roundTrip(SERVERBOUND, BLOCK_DIG, protocol, out -> {
            out.writeByte(0);
            (protocol < 477 ? BlockPosition.LEGACY_STREAM_CODEC : BlockPosition.WIRE_STREAM_CODEC).encode(out, TARGET);
            out.writeByte(Direction.UP.getIndex());
            if (protocol >= 759) out.writeByte(83);
          });
          dig.setAction(action);
          var event = new PacketReceiveEvent(user, dig);
          PacketEventBus.dispatch(event);
          assertTrue(event.isCancelled(), action + " on " + protocol);
          assertFalse(inventory.handActive());
          assertFalse(inventory.releaseItemNextTick);
          assertItemRelease(protocol);
          assertFalse(meta.isBreakingBlock);
          assertFalse(user.meta().attack().inBreakProcess);
          assertFalse(completion.metaOf(user).breakProcess);
          assertTrue(pendingInteractions(meta).isEmpty());
          assertAcknowledgement(protocol, 83);
          assertEquals(1, scheduled.size());
          scheduled.remove().run();
          assertCorrection(protocol, protocol == 47 ? (1 << 4) | 3 : serverStateId);
          inventory.tickComplete();
        }
      }
    }
  }

  @Test
  void placementVetoIsConsumedOnceAndDoesNotCarryIntoAnotherRestriction() throws Exception {
    var actions = new InteractionTestSupport().multiActions;
    User user = miningUser(777);
    UserRepository.manuallyRegisterUser(user.player(), user);
    var target = (Block) Proxy.newProxyInstance(Block.class.getClassLoader(), new Class<?>[]{Block.class},
      (proxy, method, args) -> method.getName().equals("getLocation") ? TARGET.toLocation(user.player().getWorld()) : null);
    var requests = new ArrayList<CorrectionType>();
    try (var modules = new NativeFeedbackTestSupport(); var listener = new CorrectionListener(modules, event -> {
      requests.add(event.type());
      event.setCancelled(requests.size() == 1 || requests.size() == 3);
    })) {
      var violations = user.meta().violationLevel();
      violations.denyPlacementAndAttacksUntilNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
      var placement = placement(user, placementPacket(777));
      assertFalse(actions.cancelInvalidPlacement(user, new TestCancellable(), placement));
      var event = new BlockPlaceEvent(target, null, target, null, user.player(), true);
      actions.preventPlacement(event);
      assertFalse(event.isCancelled());
      assertEquals(List.of(CorrectionType.BLOCK_PLACEMENT_PREVENTION), requests);
      actions.preventPlacement(event);
      assertTrue(event.isCancelled());
      assertFalse(actions.cancelInvalidPlacement(user, new TestCancellable(), placement));
      violations.denyPlacementAndAttacksUntilNanos++;
      event.setCancelled(false);
      actions.preventPlacement(event);
      assertTrue(event.isCancelled());
      assertEquals(4, requests.size());
      assertNull(channel.readOutbound());
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  @Test
  void movementDenialCorrectsPlacementsWithoutBlockingOrdinaryItemUse() throws Exception {
    var checks = new InteractionTestSupport();
    try (var modules = new NativeFeedbackTestSupport()) {
      for (int protocol : new int[]{47, 777}) {
        User user = miningUser(protocol);
        UserRepository.manuallyRegisterUser(user.player(), user);
        try {
          var placement = placement(user, placementPacket(protocol));
          var cancellation = new TestCancellable();
          var violations = user.meta().violationLevel();
          violations.denyPlacementAndAttacksUntilNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
          placement.overrideType(InteractionType.INTERACT);
          assertFalse(checks.multiActions.cancelInvalidPlacement(user, cancellation, placement));
          placement.overrideType(InteractionType.EMPTY_INTERACT);
          assertFalse(checks.multiActions.cancelInvalidPlacement(user, cancellation, placement));
          assertFalse(cancellation.isCancelled());
          placement.overrideType(InteractionType.PLACE);
          assertTrue(checks.multiActions.cancelInvalidPlacement(user, cancellation, placement));
          assertTrue(cancellation.isCancelled());
          assertAcknowledgement(protocol, 83);
          assertPlacementCorrection(protocol);

          var event = new BlockPlaceEvent(null, null, null, null, user.player(), true);
          checks.multiActions.preventPlacement(event);
          assertTrue(event.isCancelled());
          violations.denyPlacementAndAttacksUntilNanos = System.nanoTime();
          event.setCancelled(false);
          checks.multiActions.preventPlacement(event);
          assertFalse(event.isCancelled());
          assertFalse(checks.multiActions.cancelInvalidPlacement(user, new TestCancellable(), placement));
        } finally {
          UserRepository.unregisterUser(user.player());
        }
      }
    }
  }

  @Test
  void onlyPlacementDuringAnUnfinishedBreakIsCancelledAndAcknowledged() throws Exception {
    Interaction check = linkInteraction();
    var actions = new MultiActions(check);
    ItemProperties.setup();
    blocks.horizontalFill(TARGET.getY());
    try (var ignored = offlineViolations()) {
      for (int protocol : new int[]{47, 758, 759, 777}) {
        User user = miningUser(protocol);
        var meta = (Interaction.InteractionMeta) user.checkMetadata(Interaction.InteractionMeta.class);
        var event = new TestCancellable();
        var placement = placement(user, placementPacket(protocol));
        assertFalse(actions.cancelInvalidPlacement(user, event, placement));
        holdNextBreak(user, meta);
        blockDamage = 0.25f;
        for (int i = 0; i < 5; i++) miningTick(user);
        dig(user, START_DESTROY_BLOCK, false);
        assertTrue(meta.isBreakingBlock);
        placement.overrideType(InteractionType.INTERACT);
        assertFalse(actions.cancelInvalidPlacement(user, event, placement));
        placement.overrideType(InteractionType.EMPTY_INTERACT);
        assertFalse(actions.cancelInvalidPlacement(user, event, placement));
        placement.overrideType(InteractionType.PLACE);
        user.meta().abilities().setGameMode(GameMode.CREATIVE);
        assertFalse(actions.cancelInvalidPlacement(user, event, placement));
        user.meta().abilities().setGameMode(GameMode.SURVIVAL);
        field(Check.class, "enabled").set(check, false);
        assertFalse(actions.cancelInvalidPlacement(user, event, placement));
        field(Check.class, "enabled").set(check, true);
        assertFalse(event.isCancelled());
        var inventory = user.meta().inventory();
        if (protocol >= 107) {
          setOffhandItem(user, "shield");
          assertTrue(inventory.activateHandIfUsable(PlayerHand.OFF_HAND));
        }
        assertTrue(actions.cancelInvalidPlacement(user, event, placement));
        assertTrue(event.isCancelled());
        assertFalse(inventory.handActive());
        assertFalse(inventory.releaseItemNextTick);
        if (protocol >= 107) {
          assertItemRelease(protocol);
        } else {
          assertNull(channel.readInbound());
          assertEquals(0, inventory.lastFoodConsumptionBlockRequest);
        }
        assertTrue(meta.isBreakingBlock);
        assertAcknowledgement(protocol, 83);
        assertPlacementCorrection(protocol);

        event.setCancelled(false);
        dig(user, ABORT_DESTROY_BLOCK, false);
        assertFalse(actions.cancelInvalidPlacement(user, event, placement));
        dig(user, START_DESTROY_BLOCK, false);
        for (int i = 0; i < 4; i++) miningTick(user);
        dig(user, STOP_DESTROY_BLOCK, false);
        assertFalse(actions.cancelInvalidPlacement(user, event, placement));
        for (int i = 0; i < 5; i++) miningTick(user);
        dig(user, START_DESTROY_BLOCK, TARGET.up(), false);
        assertFalse(actions.cancelInvalidPlacement(user, event, placement), "target is now air");
        assertFalse(meta.isBreakingBlock);
        assertFalse(user.meta().attack().inBreakProcess);
        dig(user, START_DESTROY_BLOCK, false);
        assertTrue(meta.isBreakingBlock);
        PacketEventBus.dispatch(new PacketSendEvent(user, WirePackets.createPlayPacket(RESPAWN, protocol)));
        assertFalse(actions.cancelInvalidPlacement(user, event, placement));
        equipInstantMiningTool(user);
        dig(user, START_DESTROY_BLOCK, false);
        assertFalse(actions.cancelInvalidPlacement(user, event, placement), "instant break");
        assertFalse(event.isCancelled());
        assertNull(channel.readOutbound());
      }
    }
  }

  private static final class TestCancellable implements Cancellable {
    private boolean cancelled;

    @Override public boolean isCancelled() { return cancelled; }
    @Override public void setCancelled(boolean value) { cancelled = value; }
  }

  private void holdNextBreak(User user, Interaction.InteractionMeta meta) throws Exception {
    pendingInteractions(meta).add(new BlockInteraction(0, null, user.player().getWorld(), user.player(), TARGET,
      1, InteractionType.START_BREAK, null, null, null, START_DESTROY_BLOCK, 0, 0, 0, -1));
    meta.remainingBlockStart = 1;
  }

  private AutoCloseable offlineViolations() throws Exception {
    var server = field(Bukkit.class, "server");
    var previous = server.get(null);
    var modules = new NativeFeedbackTestSupport();
    modules.register(new ViolationProcessor());
    // Offline player lookup makes the violation processor request a correction.
    server.set(null, Proxy.newProxyInstance(Server.class.getClassLoader(), new Class<?>[]{Server.class},
      (proxy, method, args) -> null));
    return () -> {
      server.set(null, previous);
      modules.close();
    };
  }

  private void assertPlacementCorrection(int protocol) {
    assertEquals(1, scheduled.size());
    scheduled.remove().run();
    Set<BlockPosition> expected = new HashSet<>();
    expected.add(TARGET);
    for (Direction face : Direction.values()) expected.add(TARGET.offset(face));
    while (!expected.isEmpty()) {
      ByteBuf bytes = channel.readOutbound();
      assertNotNull(bytes);
      try {
        SingleBlockChangePacket change = WirePackets.decodePacket(CLIENTBOUND, PLAY, protocol, bytes);
        assertTrue(expected.remove(change.blockUpdate().position()));
      } finally {
        bytes.release();
      }
    }
    assertNull(channel.readOutbound());
  }

  private void assertAcknowledgement(int protocol, int sequence) {
    if (protocol >= 759) {
      ByteBuf bytes = channel.readOutbound();
      assertNotNull(bytes);
      try {
        BlockChangedAckPacket ack = WirePackets.decodePacket(CLIENTBOUND, PLAY, protocol, bytes);
        assertEquals(sequence, ack.sequenceNumber().getAsInt());
      } finally {
        bytes.release();
      }
    }
    assertNull(channel.readOutbound());
  }

  @Test
  void onlyAForwardedRespawnEndsMiningAndDiscardsPendingCorrections() throws Exception {
    linker.linkSubscriptionsIn(new CivbreakHeuristic(enabledCheck(Killaura.class)));
    for (int protocol : new int[]{47, 767, 777}) {
      User user = miningUser(protocol);
      var finish = completion.metaOf(user);
      var start = restart.metaOf(user);
      var target = field(start.getClass(), "targetBlockPosition");
      var cancelStop = field(start.getClass(), "cancelNextStop");
      assertFalse(dig(user, START_DESTROY_BLOCK, false).isCancelled());
      miningTick(user);
      finish.balance = 1;
      double restartBefore = restartBalance(user);
      cancelStop.setBoolean(start, true);
      var respawn = WirePackets.<Packet>createPlayPacket(RESPAWN, protocol);
      PacketEventBus.dispatch(new PacketSendEvent(user, respawn, true));
      assertTrue(finish.breakProcess);
      assertEquals(TARGET, target.get(start));
      assertTrue(cancelStop.getBoolean(start));

      PacketEventBus.dispatch(new PacketSendEvent(user, respawn));
      assertFalse(finish.breakProcess);
      assertNull(finish.targetBlockPosition);
      assertNull(target.get(start));
      assertFalse(cancelStop.getBoolean(start));
      assertEquals(1, finish.balance);
      assertEquals(restartBefore, restartBalance(user));
      assertFalse(dig(user, START_DESTROY_BLOCK, false).isCancelled());
      for (int tick = 0; tick < 3; tick++) {
        miningTick(user);
      }
      assertFalse(dig(user, STOP_DESTROY_BLOCK, false).isCancelled());
      assertTrue(restartBalance(user) <= restartBefore, "the previous life cannot impose a restart delay");
      assertTrue(finish.balance < 1, "the new break must only decay the previous balance");
      assertTrue(scheduled.isEmpty());
    }
  }

  @Test
  void aLegacyStopCannotCompleteAnOldBreakAfterRespawn() throws Exception {
    linker.linkSubscriptionsIn(new CivbreakHeuristic(enabledCheck(Killaura.class)));
    User user = miningUser(47);
    assertFalse(dig(user, START_DESTROY_BLOCK, false).isCancelled());
    PacketEventBus.dispatch(new PacketSendEvent(user, WirePackets.createPlayPacket(RESPAWN, 47)));
    assertTrue(dig(user, STOP_DESTROY_BLOCK, false).isCancelled());
  }

  @Test
  void respawnDiscardsHeldAndSpeculativeInteractionsBeforeTheNextMovement() throws Exception {
    var interaction = linkInteraction();
    for (int protocol : new int[]{47, 759, 777}) {
      User user = user(protocol);
      var meta = (Interaction.InteractionMeta) user.checkMetadata(Interaction.InteractionMeta.class);
      holdNextBreak(user, meta);
      var packet = placementPacket(protocol);
      var held = placement(user, packet);
      held.holdPlacement(binding, packet);
      meta.speculativeInteraction = held;
      pendingInteractions(meta).add(held);
      var respawn = WirePackets.<Packet>createPlayPacket(RESPAWN, protocol);
      PacketEventBus.dispatch(new PacketSendEvent(user, respawn, true));
      assertEquals(2, pendingInteractions(meta).size());
      assertSame(held, meta.speculativeInteraction);
      assertEquals(1, meta.remainingBlockStart);

      PacketEventBus.dispatch(new PacketSendEvent(user, respawn));
      assertTrue(pendingInteractions(meta).isEmpty());
      assertNull(meta.speculativeInteraction);
      assertEquals(0, meta.remainingBlockStart);
      assertFalse(interaction.receiveMovement(user));
      held.replay();
      assertNull(channel.readInbound());
      assertNull(channel.readOutbound());
    }
  }

  @Test
  void nativeStopCancellationClearsOtherChecksMiningStateBeforeTheNextPacket() throws Exception {
    linkInteraction();
    var civbreak = new CivbreakHeuristic(enabledCheck(Killaura.class));
    linker.linkSubscriptionsIn(civbreak);
    MinecraftVersion.setCurrent(VER1_8_0);
    User user = user(47);
    var interaction = (Interaction.InteractionMeta) user.checkMetadata(Interaction.InteractionMeta.class);
    var mining = field(CivbreakHeuristic.CivbreakMeta.class, "isMining");
    mining.setBoolean(civbreak.metaOf(user), true);
    interaction.isBreakingBlock = user.meta().attack().inBreakProcess = true;
    loaded = false;
    dig(user, DROP_ITEM, false);
    assertTrue(interaction.isBreakingBlock);
    assertTrue(mining.getBoolean(civbreak.metaOf(user)));
    cancelStop(user);
    assertFalse(user.meta().attack().inBreakProcess);
    assertTrue(user.meta().attack().lastBreak > 0);
    assertFalse(interaction.isBreakingBlock);
    assertFalse(mining.getBoolean(civbreak.metaOf(user)));

    // A stop with no start still gets any pending break-speed correction.
    cancelStop(user);
    interaction.isBreakingBlock = user.meta().attack().inBreakProcess = true;
    assertTrue(dig(user, STOP_DESTROY_BLOCK, false).isCancelled());
    assertFalse(interaction.isBreakingBlock);
    assertFalse(user.meta().attack().inBreakProcess);
  }

  private void cancelStop(User user) throws Exception {
    var start = restart.metaOf(user);
    field(start.getClass(), "cancelNextStop").setBoolean(start, true);
    int before = inventoryUpdates;
    assertTrue(dig(user, STOP_DESTROY_BLOCK, false).isCancelled());
    assertEquals(before, inventoryUpdates);
    assertEquals(1, scheduled.size());
    scheduled.remove().run();
    assertEquals(before + 1, inventoryUpdates);
  }

  @Test
  void heldMiningStartLeavesAcknowledgementToTheServerAndKeepsItsAction() throws Exception {
    linkInteraction();
    blocks.horizontalFill(TARGET.getY());
    var civbreak = new CivbreakHeuristic(enabledCheck(Killaura.class));
    linker.linkSubscriptionsIn(civbreak);
    for (int protocol : new int[]{47, 477, 759, 777}) {
      User user = user(protocol);
      var meta = (Interaction.InteractionMeta) user.checkMetadata(Interaction.InteractionMeta.class);
      var pending = pendingInteractions(meta);
      holdNextBreak(user, meta);
      MutableBlockDigPacket start = roundTrip(SERVERBOUND, BLOCK_DIG, protocol, out -> {
        out.writeByte(0);
        (protocol < 477 ? BlockPosition.LEGACY_STREAM_CODEC : BlockPosition.WIRE_STREAM_CODEC).encode(out, TARGET);
        out.writeByte(Direction.UP.getIndex());
        if (protocol >= 759) out.writeByte(83);
      });
      var event = new PacketReceiveEvent(user, start);
      PacketEventBus.dispatch(event);
      assertTrue(event.isCancelled());
      assertTrue(meta.isBreakingBlock);
      assertTrue(field(CivbreakHeuristic.CivbreakMeta.class, "isMining").getBoolean(civbreak.metaOf(user)));
      assertEquals(2, pending.size());
      assertNull(channel.readOutbound(), "A held action is still predicted by the client");

      start.setAction(STOP_DESTROY_BLOCK);
      start.setBlockPosition(BlockPosition.ORIGIN);
      start.setDirection(Direction.DOWN);
      BlockPosition corrected = TARGET.up();
      BlockInteraction held = pending.get(1);
      boolean retarget = protocol == 477 || protocol == 777;
      if (retarget) held.replay(corrected, Direction.WEST);
      else held.replay();
      held.replay();
      assertNull(channel.readOutbound(), "The server will acknowledge the replay");
      ByteBuf bytes = channel.readInbound();
      assertNotNull(bytes);
      try {
        BlockDigPacket replay = WirePackets.decodeServerboundPacket(PLAY, protocol, bytes);
        assertEquals(START_DESTROY_BLOCK, replay.action());
        assertEquals(retarget ? corrected : TARGET, replay.blockPosition());
        assertEquals(retarget ? Direction.WEST : Direction.UP, replay.direction());
        assertEquals(start.sequenceNumber(), replay.sequenceNumber());
      } finally {
        bytes.release();
      }
      assertNull(channel.readInbound());
    }
  }

  @Test
  void instantBreakBeforeTheLookPacketKeepsItsPredictionUntilTheServerResponds() throws Exception {
    Interaction check = linkInteraction();
    User user = user(777);
    UserRepository.manuallyRegisterUser(user.player(), user);
    Field permission = field(WorldPermission.class, "blockBreakPermissionCheck");
    Object previous = permission.get(null);
    try {
      permission.set(null, (BlockBreakPermissionCheck) (player, block) -> true);
      equipInstantMiningTool(user);
      blocks.horizontalFill(63);
      var movement = user.meta().movement();
      movement.positionX = movement.lastPositionX = 0.5;
      movement.positionY = movement.lastPositionY = 64;
      movement.positionZ = movement.lastPositionZ = 0.5;
      movement.setVerifiedPosition(movement.position());
      movement.setRotation(0, 0);
      BlockPosition target = new BlockPosition(0, 63, 2);
      MutableBlockDigPacket dig = roundTrip(SERVERBOUND, BLOCK_DIG, 777, out -> {
        out.writeByte(0);
        BlockPosition.WIRE_STREAM_CODEC.encode(out, target);
        out.writeByte(Direction.UP.getIndex()).writeByte(83);
      });
      var event = new PacketReceiveEvent(user, dig);
      PacketEventBus.dispatch(event);
      assertTrue(event.isCancelled());
      assertNull(channel.readInbound());
      assertNull(channel.readOutbound());

      // The next look confirms the click. An earlier ack would restore the mined block.
      movement.setRotation(0, 45);
      assertTrue(check.receiveMovement(user));
      ByteBuf bytes = channel.readInbound();
      assertNotNull(bytes);
      try {
        BlockDigPacket replay = WirePackets.decodeServerboundPacket(PLAY, 777, bytes);
        assertEquals(target, replay.blockPosition());
        assertEquals(83, replay.sequenceNumber().getAsInt());
      } finally {
        bytes.release();
      }
      assertFalse(check.receiveMovement(user));
      assertNull(channel.readInbound());
      assertNull(channel.readOutbound());
    } finally {
      permission.set(null, previous);
      UserRepository.unregisterUser(user.player());
    }
  }

  @Test
  void missedPlacementAcknowledgesOnlyTheWireSequenceAfterTheFinalRaytrace() throws Exception {
    Interaction check = linkInteraction();
    for (int protocol : new int[]{758, 759, 777}) {
      User user = user(protocol);
      UserRepository.manuallyRegisterUser(user.player(), user);
      var applied = new ArrayList<String>();
      try (var modules = new NativeFeedbackTestSupport()) {
        modules.register(new CorrectionProcessor(applied::add));
        var packet = placementPacket(protocol);
        var held = placement(user, packet);
        held.holdPlacement(binding, packet);
        var meta = (Interaction.InteractionMeta) user.checkMetadata(Interaction.InteractionMeta.class);
        pendingInteractions(meta).add(held);
        assertNull(channel.readOutbound());
        assertTrue(applied.isEmpty());
        assertTrue(check.receiveMovement(user));
        assertFalse(check.receiveMovement(user));
        assertEquals(1, applied.size());
        assertTrue(applied.getFirst().contains("BLOCK_PLACEMENT_PREVENTION"));
        held.replay();
        assertNull(channel.readInbound());
        assertAcknowledgement(protocol, 83);
      } finally {
        UserRepository.unregisterUser(user.player());
      }
    }
  }

  @Test
  void cancelledPlacementPreventionReplaysTheOriginalAndLeavesAcknowledgementToTheServer() throws Exception {
    Interaction check = linkInteraction();
    User user = user(777);
    UserRepository.manuallyRegisterUser(user.player(), user);
    try (var modules = new NativeFeedbackTestSupport(); var listener = new CorrectionListener(modules, event -> {
      assertEquals(CorrectionType.BLOCK_PLACEMENT_PREVENTION, event.type());
      event.setCancelled(true);
    })) {
      var packet = placementPacket(777);
      var held = placement(user, packet);
      held.holdPlacement(binding, packet);
      pendingInteractions((Interaction.InteractionMeta) user.checkMetadata(Interaction.InteractionMeta.class)).add(held);
      assertTrue(check.receiveMovement(user));
      assertNull(channel.readOutbound());
      ByteBuf bytes = channel.readInbound();
      assertNotNull(bytes);
      try {
        var replay = (MutableUseItemOnPacket) WirePackets.decodeServerboundPacket(PLAY, 777, bytes);
        assertEquals(TARGET, replay.blockPosition());
        assertEquals(packet.sequenceNumber(), replay.sequenceNumber());
      } finally {
        bytes.release();
      }
      assertFalse(held.hasHeldPacket());
      assertTrue(scheduled.isEmpty());
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  @Test
  void placementRedirectionReplaysOnceAndOnlyRecordsAChangedTarget() throws Exception {
    User user = user(777);
    var applied = new ArrayList<String>();
    var requests = new ArrayList<CorrectionType>();
    try (var modules = new NativeFeedbackTestSupport(); var listener = new CorrectionListener(modules, event -> {
      requests.add(event.type());
      event.setCancelled(requests.size() == 1);
    })) {
      modules.register(new CorrectionProcessor(applied::add));
      for (int attempt = 0; attempt < 3; attempt++) {
        var packet = placementPacket(777);
        var held = placement(user, packet);
        held.holdPlacement(binding, packet);
        var hit = new MovingObjectPosition(1, 1, 1, Direction.UP, attempt == 2 ? TARGET : TARGET.east());
        assertEquals(attempt != 0, held.redirect(user, hit));
        assertFalse(held.redirect(user, hit));
        ByteBuf bytes = channel.readInbound();
        assertNotNull(bytes);
        try {
          var replay = (MutableUseItemOnPacket) WirePackets.decodeServerboundPacket(PLAY, 777, bytes);
          assertEquals(attempt == 1 ? TARGET.east() : TARGET, replay.blockPosition());
          assertEquals(packet.sequenceNumber(), replay.sequenceNumber());
        } finally {
          bytes.release();
        }
        assertNull(channel.readInbound());
        assertNull(channel.readOutbound());
      }
      assertEquals(List.of(CorrectionType.BLOCK_PLACEMENT_REDIRECTION, CorrectionType.BLOCK_PLACEMENT_REDIRECTION), requests);
      assertEquals(1, applied.size());
      assertTrue(applied.getFirst().contains("BLOCK_PLACEMENT_REDIRECTION"));
    }
  }

  private MutableUseItemOnPacket placementPacket(int protocol) {
    MutableUseItemOnPacket packet = WirePackets.createPlayPacket(USE_ITEM_ON, protocol);
    packet.setBlockPosition(TARGET);
    packet.setDirection(Direction.UP);
    packet.setHitPosition(new RawVector3d(0.5, 1, 0.5));
    if (protocol >= 759) packet.setSequenceNumber(83);
    return packet;
  }

  private BlockInteraction placement(User user, MutableUseItemOnPacket packet) {
    // Start after placement classification, which requires a live Bukkit material registry.
    return new BlockInteraction(0, null, user.player().getWorld(), user.player(), TARGET,
      Direction.UP.getIndex(), InteractionType.PLACE, Material.DIRT, null, packet.hand(), null,
      0.5f, 1, 0.5f, packet.sequenceNumber().orElse(-1));
  }

  @SuppressWarnings("unchecked")
  private List<BlockInteraction> pendingInteractions(Interaction.InteractionMeta meta) throws Exception {
    return (List<BlockInteraction>) field(meta.getClass(), "interactionList").get(meta);
  }

  private Interaction linkInteraction() throws Exception {
    var check = new InteractionTestSupport().interaction;
    linker.linkSubscriptionsIn(check);
    return check;
  }

  private int ticks(User user) throws Exception {
    var meta = restart.metaOf(user);
    return field(meta.getClass(), "ticks").getInt(meta);
  }

  @Test
  void syntheticItemReleaseReachesTheServerWithoutConsumingTheNextDig() throws Exception {
    var observed = new ArrayList<PlayerDigAction>();
    var listener = PacketEventBus.addListener(event -> observed.add(((BlockDigPacket) event.packet()).action()), BLOCK_DIG);
    try {
      for (int protocol : new int[]{47, 759, 777}) {
        User user = user(protocol);
        user.sendItemRelease(Material.BOW);
        assertItemRelease(protocol);
        assertTrue(user.meta().inventory().blockNextArrow);
        assertTrue(observed.isEmpty());
        dig(user, DROP_ITEM, false);
        assertEquals(List.of(DROP_ITEM), observed);
        observed.clear();
      }
    } finally {
      PacketEventBus.removeListener(listener);
    }
  }

  private void assertItemRelease(int protocol) {
    ByteBuf bytes = channel.readInbound();
    assertNotNull(bytes);
    try {
      BlockDigPacket release = WirePackets.decodeServerboundPacket(PLAY, protocol, bytes);
      assertEquals(RELEASE_USE_ITEM, release.action());
      assertTrue(release.isCanonicalItemUseRelease());
      assertEquals(protocol >= 759 ? 0 : -1, release.sequenceNumber().orElse(-1));
    } finally {
      bytes.release();
    }
    assertNull(channel.readInbound());
  }

  private void assertCorrection(int protocol, int stateId) {
    ByteBuf bytes = channel.readOutbound();
    assertNotNull(bytes);
    try {
      SingleBlockChangePacket packet = WirePackets.decodePacket(CLIENTBOUND, PLAY, protocol, bytes);
      BlockUpdate update = packet.blockUpdate();
      assertEquals(TARGET, update.position());
      assertEquals(stateId, update.stateId());
    } finally {
      bytes.release();
    }
    assertNull(channel.readOutbound());
  }

  private User user(int protocol) throws Exception {
    var world = FakeWorldFactory.createWorld((name, args) -> switch (name) {
      case "isChunkLoaded" -> loaded;
      case "getBlockAt" -> block;
      default -> null;
    });
    UUID id = UUID.randomUUID();
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getUniqueId" -> id;
      case "getWorld" -> world;
      case "isOnGround" -> true;
      case "getLocation" -> new Location(world, 0, 64, 0);
      case "updateInventory" -> ++inventoryUpdates;
      default -> null;
    });
    User user = UserFactory.createTestUserFor(player, (ignored, method) -> switch (method) {
      case "binding" -> binding;
      case "blockCache" -> blocks;
      case "protocolVersion" -> protocol;
      case "latency" -> 0;
      default -> null;
    });
    field(Binding.class, "user").set(binding, user);
    field(Binding.class, "protocolVersion").set(binding, protocol);
    setHotbarItem(user, 0, null);
    user.meta().movement().setOnGround(true);
    return user;
  }

  private static void equipInstantMiningTool(User user) {
    setHotbarItem(user, 0, "diamond_pickaxe");
    user.meta().abilities().potions().put(MinecraftKey.withDefaultNamespace("haste"), new Effect(63, 200, false, 0));
  }

  private static PacketReceiveEvent dig(User user, PlayerDigAction action, boolean cancelled) {
    return dig(user, action, action == DROP_ITEM ? BlockPosition.ORIGIN : TARGET, cancelled);
  }

  private static PacketReceiveEvent dig(User user, PlayerDigAction action, BlockPosition position, boolean cancelled) {
    MutableBlockDigPacket packet = WirePackets.createPlayPacket(BLOCK_DIG, user.protocolVersion());
    packet.setAction(action);
    packet.setBlockPosition(position);
    var event = new PacketReceiveEvent(user, packet, cancelled);
    PacketEventBus.dispatch(event);
    return event;
  }

  private static void movement(User user, Client type, boolean cancelled) {
    var event = new PacketReceiveEvent(user, WirePackets.createPlayPacket(type, user.protocolVersion()), cancelled);
    PacketEventBus.dispatch(event);
  }

  private static Field field(Class<?> owner, String name) throws Exception {
    var field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }

  private static <T extends Check> T enabledCheck(Class<T> type) throws Exception {
    T check = type.cast(ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(type, Object.class.getConstructor()).newInstance());
    field(Check.class, "enabled").set(check, true);
    return check;
  }
}

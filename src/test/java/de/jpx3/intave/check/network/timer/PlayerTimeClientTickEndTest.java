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

package de.jpx3.intave.check.network.timer;

import ac.intave.access.event.CorrectionType;
import de.jpx3.intave.check.CheckStatistics;
import de.jpx3.intave.check.network.Timer;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.CorrectionListener;
import de.jpx3.intave.module.correction.CorrectionProcessor;
import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.feedback.FeedbackTestClient;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.linker.OneForAll;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.player.MetadataTracker;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.module.violation.ViolationProcessor;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.ClientTickEndPacket;
import de.jpx3.intave.packet.contract.immutable.PlayerMovement;
import de.jpx3.intave.packet.contract.mutable.MutableAttackEntityPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerLookPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.HitboxSize;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.PositionMoveRotation;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.ConnectionMetadata;
import java.util.ArrayList;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.concurrent.TimeUnit;

import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.packet.contract.PacketType.Client.FINISH_CONFIGURATION;
import static org.junit.jupiter.api.Assertions.*;

final class PlayerTimeClientTickEndTest {
  private static final long TICK_NANOS = TimeUnit.MILLISECONDS.toNanos(50);
  private static final long MAX_LEAD_NANOS = TimeUnit.MILLISECONDS.toNanos(49);
  private static final int PASSENGER_TICKS = 101;

  private NativeFeedbackTestSupport feedback;
  private Timer timerCheck;
  private PlayerTime check;
  private Server savedServer;
  private Map<Class<?>, Object> modules;
  private Object savedProcessor;
  private int reports;
  private long now = TimeUnit.SECONDS.toNanos(10);

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() throws Exception {
    feedback = new NativeFeedbackTestSupport();
    var support = new TimerTestSupport(() -> now);
    timerCheck = support.timer;
    check = support.playerTime;
    feedback.linker.linkSubscriptionsIn(check);

    var pool = field(Modules.class, "pool").get(null);
    modules = (Map<Class<?>, Object>) field(pool.getClass(), "moduleClassMappings").get(pool);
    savedProcessor = modules.put(ViolationProcessor.class, new ViolationProcessor());
    savedServer = Bukkit.getServer();
    var defaultWorld = FakeWorldFactory.createWorld((m, a) -> null);
    field(Bukkit.class, "server").set(null, Proxy.newProxyInstance(Server.class.getClassLoader(), new Class<?>[]{Server.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "getPlayer" -> {
          reports++;
          yield null;
        }
        case "getWorlds" -> List.of(defaultWorld);
        default -> null;
      }));
  }

  @AfterEach
  void tearDown() throws Exception {
    field(Bukkit.class, "server").set(null, savedServer);
    if (savedProcessor == null) modules.remove(ViolationProcessor.class);
    else modules.put(ViolationProcessor.class, savedProcessor);
    feedback.close();
  }

  @Test
  void modernClientsTrackBalanceOnClientTickEndInsteadOfMovement() throws Exception {
    for (int protocol : new int[]{768, 777}) {
      reports = 0;
      try (var client = new FeedbackTestClient(protocol)) {
        var timer = metaOf(client);
        var movement = client.user.meta().movement();
        Position home = new Position(5, 64, -3);
        movement.setVerifiedLastPosition(home, "test");
        timer.gameJoinReceived = true;
        long startTime = now + TimeUnit.MILLISECONDS.toNanos(500);
        timer.time = startTime;
        timer.queuedLimit = startTime - TICK_NANOS;

        // Multiple movement packets on 1.21.2+ must not advance or flag the balance clock.
        check.receiveMovement(client.user);
        check.receiveMovement(client.user);
        assertEquals(startTime, timer.time);
        assertEquals(0, reports);
        assertTrue(client.teleports.isEmpty());

        // Stationary client_tick_end advances the clock, updates limitToBeApplied, and flags.
        client.receiveClientTickEnd();
        assertEquals(timer.queuedLimit, timer.limitToBeApplied);
        assertEquals(startTime + TICK_NANOS - TimeUnit.MILLISECONDS.toNanos(10), timer.time);
        assertEquals(1, reports);
        assertFalse(movement.invalidMovement, "client_tick_end flags outside a movement packet");
        assertEquals(List.of(home), client.teleports);
      }
    }
  }

  @Test
  void modernClientSetbackUsesPreTickPositionAndClearsAfterTick() throws Exception {
    try (var client = new FeedbackTestClient(777)) {
      var timer = metaOf(client);
      var movement = client.user.meta().movement();
      Position beforeMove = new Position(1, 64, 2);
      Position afterMove = new Position(2, 64, 2);
      movement.setVerifiedLastPosition(beforeMove, "before");
      timer.gameJoinReceived = true;
      timer.time = now + TimeUnit.MILLISECONDS.toNanos(500);

      // MovementDispatcher invokes receiveMovement before physics commits the new verified position.
      check.receiveMovement(client.user);
      movement.setVerifiedLastPosition(afterMove, "after");
      client.receiveClientTickEnd();
      assertEquals(1, reports);
      assertEquals(List.of(beforeMove), client.teleports);

      // A later stationary tick_end flag must fall back to the current verified position, not the old pre-tick one.
      timer.time = now + TimeUnit.MILLISECONDS.toNanos(500);
      client.receiveClientTickEnd();
      assertEquals(2, reports);
      assertEquals(List.of(beforeMove, afterMove), client.teleports);
    }
  }

  @Test
  void vetoedTimerSetbackPreservesMovementAndStillReportsTheViolation() throws Exception {
    var applied = new ArrayList<String>();
    feedback.register(new CorrectionProcessor(applied::add));
    try (var client = new FeedbackTestClient(47); var listener = new CorrectionListener(feedback, event -> {
      assertEquals(CorrectionType.MOVEMENT_SETBACK, event.type());
      event.setCancelled(true);
    })) {
      var timer = metaOf(client);
      timer.gameJoinReceived = true;
      timer.time = now + TimeUnit.MILLISECONDS.toNanos(500);
      timer.queuedLimit = timer.time - TICK_NANOS;
      check.receiveMovement(client.user);
      assertEquals(1, reports);
      assertFalse(client.user.meta().movement().invalidMovement);
      assertTrue(client.teleports.isEmpty());
      assertTrue(applied.isEmpty());
    }
  }

  @Test
  void legacyClientsKeepUsingMovementAndExemptVehicles() throws Exception {
    for (int protocol : new int[]{47, 767}) {
      reports = 0;
      try (var client = new FeedbackTestClient(protocol)) {
        var timer = metaOf(client);
        var movement = client.user.meta().movement();
        Position pos = new Position(3, 70, 4);
        movement.setVerifiedLastPosition(pos, "test");
        timer.gameJoinReceived = true;
        long startTime = now + TimeUnit.MILLISECONDS.toNanos(500);
        timer.time = startTime;
        timer.queuedLimit = startTime - TICK_NANOS;

        check.receiveMovement(client.user);
        assertEquals(1, reports);
        assertTrue(movement.invalidMovement);
        assertEquals(List.of(pos), client.teleports);
        assertEquals(startTime + TICK_NANOS - TimeUnit.MILLISECONDS.toNanos(10), timer.time);

        // Mounted legacy players remain excluded while still propagating queuedLimit.
        movement.invalidMovement = false;
        movement.restoreRecordedVehicle(new Entity(99, null, false));
        long mountedTime = now + TimeUnit.MILLISECONDS.toNanos(500);
        long queued = mountedTime - TICK_NANOS;
        timer.time = mountedTime;
        timer.queuedLimit = queued;
        check.receiveMovement(client.user);
        assertEquals(1, reports);
        assertEquals(mountedTime, timer.time);
        assertEquals(queued, timer.limitToBeApplied);
      }
    }
  }

  @Test
  void aDelayedCombatApproachContributesOnlyOnceToTheSharedLevel() throws Exception {
    var blink = new MicroBlink(timerCheck, () -> TimeUnit.NANOSECONDS.toMillis(now));
    feedback.linker.linkSubscriptionsIn(blink);
    try (var client = new FeedbackTestClient(777)) {
      var movement = client.user.meta().movement();
      movement.setPast(TELEPORT, 100);
      var type = new EntityTypeData("iron_golem", HitboxSize.of(1.4f, 2.7f), 0, true, 0);
      var target = new Entity(42, type, false);
      client.user.meta().connection().tracedEntities().add(target);
      double step = 0.21586;
      for (int tick = 0; tick < 200; tick++) combatStep(client, blink, step);
      target.setPosition(0, 64, movement.positionZ + 3.27);

      // CombatApproachGameTest measured 224-243 ms gaps at 3.27-3.41 blocks from a golem.
      for (int hit = 1; hit <= 4; hit++) {
        if (hit > 1) {
          for (int tick = 0; tick < 23; tick++) combatStep(client, blink, -step);
          for (int tick = 0; tick < 22; tick++) combatStep(client, blink, step);
        }
        now += TimeUnit.MILLISECONDS.toNanos(175);
        MutableAttackEntityPacket attack = WirePackets.createPlayPacket(PacketType.Client.ATTACK_ENTITY, 777);
        attack.setEntityId(42);
        assertTrue(client.receive(new PacketReceiveEvent(client.user, attack)));
        combatStep(client, blink, step);
        // Three approaches stay below the threshold. A fourth still generates one report.
        assertEquals(hit == 4 ? 1 : 0, reports, "hit " + hit);
      }
    } finally {
      feedback.linker.removeSubscriptionsOf(blink);
    }
  }

  @Test
  void sixCombatStallsAfterUniformTicksProduceOneReport() throws Exception {
    replayCombatDelays(0, 170);
    assertEquals(1, reports);
  }

  @Test
  void combatDelayUsesActualMovementIntervals() throws Exception {
    // CombatTimingGameTest on 26.3 measured 170-172 ms gaps on retreat 10-11 ticks after a hit.
    // At 20 Hz the 22/78 ms arrival pairs have a mean of 50 ms and deviation of 28 ms.
    // Flooring to 20/70 shifts the mean to 45 ms and makes a 170 ms gap look too rare.
    replayCombatDelays(28, 120);
    assertEquals(0, reports);
  }

  @Test
  void tighterMovementTimingStillExposesCombatDelays() throws Exception {
    // 29/71 ms pairs used to land in the same bins and hide these 160 ms gaps.
    replayCombatDelays(21, 110);
    assertEquals(1, reports);
  }

  @Test
  void longerCombatStallsStillReportWithTheSameJitter() throws Exception {
    replayCombatDelays(28, 220);
    assertEquals(1, reports);
  }

  private void replayCombatDelays(int jitter, int stall) throws Exception {
    var blink = new MicroBlink(timerCheck, () -> TimeUnit.NANOSECONDS.toMillis(now));
    feedback.linker.linkSubscriptionsIn(blink);
    try (var client = new FeedbackTestClient(777)) {
      client.user.meta().movement().setPast(TELEPORT, 100);
      int previousDelay = 0;
      for (int tick = 0; tick < 720; tick++) {
        if (tick >= 600 && tick % 20 == 0) {
          MutableAttackEntityPacket attack = WirePackets.createPlayPacket(PacketType.Client.ATTACK_ENTITY, 777);
          attack.setEntityId(42);
          assertTrue(client.receive(new PacketReceiveEvent(client.user, attack)));
        }
        // Keep the 50 ms send cadence. Queued packets can arrive together, never out of order.
        int delay = tick % 2 == 0 ? jitter : 0;
        if (tick >= 600 && tick % 20 == 10) delay = stall;
        delay = Math.max(delay, previousDelay - 50);
        now += TimeUnit.MILLISECONDS.toNanos(delay - previousDelay);
        combatStep(client, blink, -0.21586);
        previousDelay = delay;
      }
    } finally {
      feedback.linker.removeSubscriptionsOf(blink);
    }
  }

  @Test
  void steadyTickEndsAtAWallDoNotLookLikeCombatLag() throws Exception {
    replayWallStops(5, 0);
    assertEquals(0, reports);
  }

  @Test
  void tickEndsArrivingTogetherAfterAStallStillReportCombatLag() throws Exception {
    replayWallStops(5, 5);
    assertTrue(reports > 0);
  }

  @Test
  void delayedBatchUsesTheEntireMovementIntervalAtTheCombatCutoff() throws Exception {
    replayWallStops(7, 5, 1);
    assertTrue(reports > 0, "399 ms between movements");
    reports = 0;
    replayWallStops(8, 5);
    assertEquals(0, reports, "450 ms between movements");
  }

  @Test
  void aDelayedBatchDuringALongerStopStaysOutsideTheCombatWindow() throws Exception {
    // The same delayed batch inside a 400 ms stop was outside the original movement window.
    replayWallStops(7, 5);
    assertEquals(0, reports);
  }

  @Test
  void delaysMoreFrequentAwayFromPlayersAreNotEntityAligned() throws Exception {
    replayApproach(false, 0, 0.22);
    assertEquals(0, reports);
    replayApproach(true, 0, 0.22);
    assertEquals(1, reports);
  }

  @Test
  void passingABystanderDoesNotTurnAnExistingApproachIntoCombatLag() throws Exception {
    // Both players have the same entity type. Their tracking order must not decide
    // whether the runner in front is within three blocks.
    replayTwoPlayers(true, true);
    assertEquals(0, reports);
    replayTwoPlayers(true, false);
    assertEquals(0, reports);
  }

  @Test
  void passingABystanderStillDetectsDelaysThatStartOnApproach() throws Exception {
    replayTwoPlayers(false, false);
    assertEquals(1, reports);
  }

  private void replayTwoPlayers(boolean alreadyClose, boolean bystanderFirst) throws Exception {
    var blink = new MicroBlink(timerCheck, () -> TimeUnit.NANOSECONDS.toMillis(now));
    feedback.linker.linkSubscriptionsIn(blink);
    try (var client = new FeedbackTestClient(777)) {
      var type = new EntityTypeData("player", HitboxSize.of(0.6f, 1.8f), 0, true, 0);
      var runner = new Entity(42, type, true);
      var bystander = new Entity(43, type, true);
      var traced = client.user.meta().connection().tracedEntities();
      traced.add(bystanderFirst ? bystander : runner);
      traced.add(bystanderFirst ? runner : bystander);
      // Run past a second player four blocks to the side after forty steps.
      var movement = client.user.meta().movement();
      bystander.setPosition(4, 64, movement.positionZ + 40 * 0.22);
      combatStep(client, blink, 0.22);
      for (int tick = 0; tick <= 80; tick++) {
        double distance = alreadyClose ? 2.4 : 3.8 - tick * 0.02;
        runner.setPosition(0, 64, movement.positionZ + distance);
        if (tick == 80) {
          MutableAttackEntityPacket attack = WirePackets.createPlayPacket(PacketType.Client.ATTACK_ENTITY, 777);
          attack.setEntityId(42);
          assertTrue(client.receive(new PacketReceiveEvent(client.user, attack)));
        }
        // The client continues at 20 TPS. A jittery connection delivers 80/20 ms pairs.
        if (tick >= 40) {
          now += TimeUnit.MILLISECONDS.toNanos(tick % 2 == 0 ? 30 : -30);
        }
        combatStep(client, blink, 0.22);
      }
    } finally {
      feedback.linker.removeSubscriptionsOf(blink);
    }
  }

  @Test
  void delayedStepAwayAfterAHitIsNotAnEntityApproach() throws Exception {
    // Cover the original four-tick pause and the five ticks observed in TimerWallGameTest.
    for (int stationaryTicks : new int[]{4, 5}) {
      reports = 0;
      replayApproach(true, stationaryTicks, -0.137);
      assertEquals(0, reports, "retreat after " + stationaryTicks + " stationary ticks");
      replayApproach(true, stationaryTicks, 0.137);
      assertEquals(1, reports, "approach after " + stationaryTicks + " stationary ticks");
    }
  }

  @Test
  void ordinaryArrivalPairsWithinFeedbackJitterDoNotFlagAnApproach() throws Exception {
    // At 50 ms send intervals these response times are ordered, with the last three delivered together.
    // The delay deviation is about 48 ms. The same 80/20 ms movement pairs fit that variation.
    replayApproach(true, 0, 0.22, 10, 60, 110, 160, 110, 60);
    assertEquals(0, reports);
  }

  @Test
  void constantFeedbackDoesNotLoosenTheApproachLimitOverTime() throws Exception {
    int[] delays = new int[1600];
    Arrays.fill(delays, 110);
    replayApproach(true, 0, 0.22, delays);
    assertEquals(1, reports);
  }

  @Test
  void crossingDelayBucketEdgesDoesNotHideARealApproach() throws Exception {
    // The true deviation is 27 ms. Rounding each reply down to a whole tick gives 35 ms.
    replayApproach(true, 0, 0.22, 49, 99, 120, 70);
    assertEquals(1, reports);
  }

  @Test
  void feedbackDeviationUsesMillisecondsAndRetainsTheDelayCapAndDecay() throws Exception {
    var connection = new ConnectionMetadata(null);
    assertEquals(0, connection.feedbackDelayDeviationMillis());
    connection.receivedTransactionAfter(49);
    connection.receivedTransactionAfter(51);
    assertEquals(1, connection.feedbackDelayDeviationMillis(), 1e-9);

    var capped = new ConnectionMetadata(null);
    capped.receivedTransactionAfter(2100);
    capped.receivedTransactionAfter(2200);
    assertEquals(0, capped.feedbackDelayDeviationMillis());
    setField(ConnectionMetadata.class, capped, "lastFeedbackDecay", 0L);
    capped.receivedTransactionAfter(1990);
    // Each of the two capped 2000 ms replies now has weight 0.6 against one new reply.
    assertEquals(10 * Math.sqrt(1.2) / 2.2, capped.feedbackDelayDeviationMillis(), 1e-8);
  }

  private void replayApproach(boolean delayedNearTarget, int stationaryTicks, double postHitStepZ,
                              int... feedbackMillis) throws Exception {
    var blink = new MicroBlink(timerCheck, () -> TimeUnit.NANOSECONDS.toMillis(now));
    feedback.linker.linkSubscriptionsIn(blink);
    try (var client = new FeedbackTestClient(777)) {
      for (int delay : feedbackMillis) {
        client.user.meta().connection().receivedTransactionAfter(delay);
      }
      var type = new EntityTypeData("player", HitboxSize.of(0.6f, 1.8f), 0, true, 0);
      var target = new Entity(42, type, true);
      client.user.meta().connection().tracedEntities().add(target);
      combatStep(client, blink, 0.22);
      // Walk up to a slower player. An 80/20 ms arrival pair still represents two ticks.
      for (int tick = 0; tick <= 80; tick++) {
        target.setPosition(0, 64, client.user.meta().movement().positionZ + 3.8 - tick * 0.02);
        if (tick == 80) {
          MutableAttackEntityPacket attack = WirePackets.createPlayPacket(PacketType.Client.ATTACK_ENTITY, 777);
          attack.setEntityId(42);
          assertTrue(client.receive(new PacketReceiveEvent(client.user, attack)));
          for (int i = 0; i < stationaryTicks; i++) {
            now += TICK_NANOS;
            client.receiveClientTickEnd();
          }
        }
        if (tick == 80 || (tick >= 40) == delayedNearTarget) {
          now += TimeUnit.MILLISECONDS.toNanos(tick % 2 == 0 ? 30 : -30);
        }
        combatStep(client, blink, tick == 80 ? postHitStepZ : 0.22);
      }
    } finally {
      feedback.linker.removeSubscriptionsOf(blink);
    }
  }

  private void replayWallStops(int ticksAtWall, int batchedTicks) throws Exception {
    replayWallStops(ticksAtWall, batchedTicks, 0);
  }

  private void replayWallStops(int ticksAtWall, int batchedTicks, int earlyArrivalMillis) throws Exception {
    var blink = new MicroBlink(timerCheck, () -> TimeUnit.NANOSECONDS.toMillis(now));
    feedback.linker.linkSubscriptionsIn(blink);
    try (var client = new FeedbackTestClient(777)) {
      client.user.meta().movement().setPast(TELEPORT, 100);
      // TimerWallGameTest on 26.3 with Speed II. The first hit was on tick 148.
      for (int tick = 0; tick < 148; tick++) {
        combatStep(client, blink, 0.30);
      }
      for (int round = 0; round < 10; round++) {
        MutableAttackEntityPacket attack = WirePackets.createPlayPacket(PacketType.Client.ATTACK_ENTITY, 777);
        attack.setEntityId(42);
        assertTrue(client.receive(new PacketReceiveEvent(client.user, attack)));

        // The observed five stationary ticks give a 300 ms movement gap including the next step.
        now += batchedTicks * TICK_NANOS - TimeUnit.MILLISECONDS.toNanos(earlyArrivalMillis);
        for (int tick = 0; tick < ticksAtWall; tick++) {
          if (tick >= batchedTicks) {
            now += TICK_NANOS;
          }
          client.receiveClientTickEnd();
        }
        for (int tick = 0; tick < 16; tick++) {
          combatStep(client, blink, tick == 0 ? -0.137 : -0.23);
        }
        for (int tick = 0; tick < 4; tick++) {
          now += TICK_NANOS;
          client.receiveClientTickEnd();
        }
        for (int tick = 0; tick < 16; tick++) {
          combatStep(client, blink, tick == 0 ? 0.137 : 0.23);
        }
      }
    } finally {
      feedback.linker.removeSubscriptionsOf(blink);
    }
  }

  private void combatStep(FeedbackTestClient client, MicroBlink blink, double dz) {
    now += TICK_NANOS;
    var movement = client.user.meta().movement();
    movement.setVerifiedLastPosition(movement.position(), "previous step");
    movement.updateMovement(0, 64, movement.positionZ + dz, 0, 0, true, false);
    blink.receiveMovement(client.user);
    client.receiveClientTickEnd();
  }

  @Test
  void combatLagRespectsMeasuredFeedbackJitter() throws Exception {
    reports = 0;
    replayCombatJitter(50, 450, 50, 450, 50, 450);
    assertEquals(0, reports);

    reports = 0;
    replayCombatJitter(50, 50, 50, 50, 50, 50);
    assertTrue(reports > 0);
  }

  private void replayCombatJitter(int... feedbackMillis) throws Exception {
    var blink = new MicroBlink(timerCheck, () -> TimeUnit.NANOSECONDS.toMillis(now));
    feedback.linker.linkSubscriptionsIn(blink);
    try (var client = new FeedbackTestClient(777)) {
      client.user.meta().movement().setPast(TELEPORT, 100);
      for (int delay : feedbackMillis) {
        client.user.meta().connection().receivedTransactionAfter(delay);
      }
      for (int tick = 0; tick < 150; tick++) {
        combatStep(client, blink, 0.22);
      }
      MutableAttackEntityPacket attack = WirePackets.createPlayPacket(PacketType.Client.ATTACK_ENTITY, 777);
      attack.setEntityId(42);
      for (int burst = 0; burst < 7; burst++) {
        assertTrue(client.receive(new PacketReceiveEvent(client.user, attack)));
        now += TimeUnit.MILLISECONDS.toNanos(170);
        combatStep(client, blink, 0.22);
        for (int follow = 0; follow < 3; follow++) {
          combatStep(client, blink, 0.22);
        }
      }
    } finally {
      feedback.linker.removeSubscriptionsOf(blink);
    }
  }

  @Test
  void passengerLooksKeepTheHeartbeatCurrentThroughDismount() throws Exception {
    linkPassengerMovement();
    assertAll(
      () -> replayPassengerRide(47),
      () -> replayPassengerRide(754),
      () -> replayPassengerRide(767),
      () -> replayPassengerRide(777)
    );
  }

  private void replayPassengerRide(int protocol) throws Exception {
    reports = 0;
    try (var client = new FeedbackTestClient(protocol)) {
      var movement = client.user.meta().movement();
      var timer = startRide(client);
      // TimerRideGameTest saw one LOOK per tick through dismount, with no vehicle moves.
      for (int tick = 0; tick < PASSENGER_TICKS; tick++) {
        rideHeartbeat(client, timer);
        MutablePlayerLookPacket look = WirePackets.createPlayPacket(PacketType.Client.LOOK, protocol);
        look.setRotation(new Rotation(0, 0));
        assertTrue(client.receive(new PacketReceiveEvent(client.user, look)));
        if (client.user.meta().protocol().sendsClientTickEnd()) client.receiveClientTickEnd();
      }
      assertEquals(timer.queuedLimit, timer.limitToBeApplied);
      assertTrue(movement.isInVehicle());
      assertEquals(0, reports);
      movement.restoreRecordedVehicle(null);
      now += TICK_NANOS;
      moveAndFinishTick(client, new Position(0.2, 64, 0), null);
      assertEquals(0, reports, "unexpected halt after dismount on " + protocol);
      assertTrue(client.teleports.isEmpty());
      assertFalse(timer.inTeleport);
    }
  }

  @Test
  void heartbeatsAloneCannotCoverAMissingPassengerStream() throws Exception {
    linkPassengerMovement();
    try (var client = new FeedbackTestClient(767)) {
      var timer = startRide(client);
      for (int tick = 0; tick < PASSENGER_TICKS; tick++) rideHeartbeat(client, timer);
      client.user.meta().movement().restoreRecordedVehicle(null);
      moveAndFinishTick(client, new Position(0.2, 64, 0), null);
      assertEquals(1, reports);
      assertTrue(timer.inTeleport);
      assertEquals(1, client.teleports.size());
    }
  }

  private void linkPassengerMovement() throws Exception {
    setField(Timer.class, timerCheck, "blinkLimit", 60);
    feedback.register(new PacketLogging());
    var dispatcher = new MovementDispatcher();
    setField(MovementDispatcher.class, dispatcher, "timerCheck", timerCheck);
    feedback.linker.linkSubscription(new OneForAll<>(dispatcher), MovementDispatcher.class.getMethod(
      "receiveMovement", User.class, PlayerMovement.class, Cancellable.class));
  }

  private PlayerTime.PlayerTimeMeta startRide(FeedbackTestClient client) {
    var movement = client.user.meta().movement();
    movement.setVerifiedLastPosition(new Position(0, 64, 0), "minecart");
    movement.restoreRecordedVehicle(new Entity(77, null, false));
    var timer = metaOf(client);
    timer.gameJoinReceived = true;
    timer.time = timer.queuedLimit = timer.limitToBeApplied = now;
    return timer;
  }

  private void rideHeartbeat(FeedbackTestClient client, PlayerTime.PlayerTimeMeta timer) {
    now += TICK_NANOS;
    check.sendHeartbeat(client.user, timer, now - TimeUnit.MILLISECONDS.toNanos(20));
    assertFalse(client.receive(client.readFeedback()));
  }

  @Test
  void modernClientsDetectTimerAndBlinkInVehiclesWithoutTeleporting() throws Exception {
    setField(Timer.class, timerCheck, "blinkLimit", 60);
    for (int protocol : new int[]{768, 777}) {
      reports = 0;
      try (var client = new FeedbackTestClient(protocol)) {
        var timer = metaOf(client);
        var movement = client.user.meta().movement();
        movement.setVerifiedLastPosition(new Position(10, 64, 10), "seat");
        movement.restoreRecordedVehicle(new Entity(77, null, false));
        timer.gameJoinReceived = true;

        long ahead = now + TimeUnit.MILLISECONDS.toNanos(500);
        timer.time = ahead;
        client.receiveClientTickEnd();
        assertEquals(1, reports);
        assertTrue(timer.lastTimerFlag > 0);
        assertEquals(ahead + TICK_NANOS - TimeUnit.MILLISECONDS.toNanos(10), timer.time);
        assertTrue(client.teleports.isEmpty(), "Passengers ignore position teleports on vanilla clients");
        assertFalse(movement.invalidMovement);

        timer.time = now - TimeUnit.SECONDS.toNanos(10);
        client.receiveClientTickEnd();
        assertEquals(1, reports);
        assertFalse(timer.inTeleport);

        // A delayed vehicle move still flags without attempting a passenger teleport.
        moveAndFinishTick(client, new Position(10.2, 64, 10), null);
        assertEquals(2, reports);
        assertTrue(timer.inTeleport);
        assertTrue(client.teleports.isEmpty());
      }
    }
  }

  private void linkMovementTickEnd() throws Exception {
    var dispatcher = new MovementDispatcher();
    feedback.linker.linkSubscription(new OneForAll<>(dispatcher), MovementDispatcher.class.getMethod(
      "receiveClientTickEnd", User.class, ClientTickEndPacket.class));
  }

  @Test
  void modernClientsExcludeDeadTeleportCreativeAndSpectatorAndAdvanceLimit() throws Exception {
    feedback.linker.linkSubscriptionsIn(new MetadataTracker());
    linkMovementTickEnd();

    try (var client = new FeedbackTestClient(777)) {
      var timer = metaOf(client);
      var movement = client.user.meta().movement();
      var abilities = client.user.meta().abilities();
      Position before = new Position(1, 64, 1);
      Position after = new Position(9, 64, 9);
      movement.setVerifiedLastPosition(before, "before");
      timer.gameJoinReceived = true;

      // The client keeps ticking until it receives the lethal health update.
      var death = client.sendHealthMetadata(0);
      long startTime = now - TimeUnit.SECONDS.toNanos(1);
      timer.time = startTime;
      long tick = movement.currentTick();
      client.receiveClientTickEnd();
      assertEquals(startTime + TICK_NANOS, timer.time);
      assertEquals(tick + 1, movement.currentTick());
      assertFalse(client.receive(death));

      // The death screen still sends client_tick_end. Exclude it and clear the pre-tick position.
      check.receiveMovement(client.user);
      movement.setVerifiedLastPosition(after, "after");
      long base = now + TimeUnit.MILLISECONDS.toNanos(500);
      timer.time = base;
      timer.queuedLimit = 1001L;
      client.receiveClientTickEnd();
      assertEquals(base, timer.time);
      assertEquals(1001L, timer.limitToBeApplied);
      assertEquals(0, reports);
      assertEquals(tick + 1, movement.currentTick());
      var revived = client.sendHealthMetadata(20);
      client.receiveClientTickEnd();
      assertEquals(base, timer.time);
      assertEquals(tick + 1, movement.currentTick());
      assertFalse(client.receive(revived));

      // Creative mode excluded.
      abilities.setGameMode(GameMode.CREATIVE);
      timer.queuedLimit = 1002L;
      client.receiveClientTickEnd();
      assertEquals(tick + 2, movement.currentTick());
      assertEquals(base, timer.time);
      assertEquals(1002L, timer.limitToBeApplied);
      assertEquals(0, reports);

      // Spectator mode excluded.
      abilities.setGameMode(GameMode.SPECTATOR);
      timer.queuedLimit = 1003L;
      client.receiveClientTickEnd();
      assertEquals(base, timer.time);
      assertEquals(1003L, timer.limitToBeApplied);
      assertEquals(0, reports);
      abilities.setGameMode(GameMode.SURVIVAL);

      // Teleport tick: PlayerTime runs before MovementDispatcher.receiveClientTickEnd, so ticksPast(TELEPORT) == 0.
      movement.activeTick(TELEPORT);
      timer.queuedLimit = 1004L;
      client.receiveClientTickEnd();
      assertEquals(base, timer.time);
      assertEquals(1004L, timer.limitToBeApplied);
      assertEquals(0, reports);
      assertEquals(1, movement.ticksPast(TELEPORT));

      // The next tick_end runs normally and uses current verified position (old preTickPosition was cleared).
      timer.time = now + TimeUnit.MILLISECONDS.toNanos(500);
      client.receiveClientTickEnd();
      assertEquals(1, reports);
      assertEquals(List.of(after), client.teleports);
    }
  }

  @Test
  void modernClientsCanConfirmMissedWireLoginViaClientTickEnd() throws Exception {
    try (var client = new FeedbackTestClient(777)) {
      var timer = metaOf(client);
      setField(Binding.class, client.binding, "connectionState", ConnectionState.CONFIGURATION);
      check.on(client.bukkitJoin());
      assertNull(client.channel.readOutbound());
      client.acknowledge(ConnectionState.CONFIGURATION, FINISH_CONFIGURATION);

      client.receiveClientTickEnd();
      var fallback = client.readFeedback();
      client.receiveClientTickEnd();
      assertNull(client.channel.readOutbound());
      assertFalse(timer.gameJoinReceived);
      assertFalse(client.receive(fallback));
      assertTrue(timer.gameJoinReceived);
    }
  }

  @Test
  void delayedTicksOnlyFlagWhenThePlayerChangesPosition() throws Exception {
    setField(Timer.class, timerCheck, "blinkLimit", 60);
    for (int protocol : new int[]{47, 767, 768, 777}) {
      reports = 0;
      try (var client = new FeedbackTestClient(protocol)) {
        var timer = metaOf(client);
        timer.gameJoinReceived = true;
        timer.time = now - TICK_NANOS;
        Position standing = new Position(7, 65, -2);
        moveAndFinishTick(client, standing, null);

        now += TimeUnit.SECONDS.toNanos(10);
        timer.queuedLimit = now;
        long beforeIdle = timer.time;
        if (client.user.meta().protocol().sendsClientTickEnd()) {
          client.receiveClientTickEnd();
        } else {
          moveAndFinishTick(client, null, null);
        }
        moveAndFinishTick(client, null, new Rotation(90, 0));
        moveAndFinishTick(client, standing, null);
        assertEquals(beforeIdle + 3 * TICK_NANOS, timer.time);
        assertEquals(timer.queuedLimit, timer.limitToBeApplied);
        assertEquals(0, reports, "stationary on " + protocol);
        assertFalse(timer.inTeleport);
        assertTrue(client.teleports.isEmpty());
        assertEquals(0, client.user.meta().connection().feedbackQueue().size());

        moveAndFinishTick(client, standing.add(0, 0.42, 0), null);
        assertEquals(1, reports, "jump on " + protocol);
        assertTrue(timer.inTeleport);
        assertEquals(List.of(standing), client.teleports);
      }
    }
  }

  private void moveAndFinishTick(FeedbackTestClient client, Position position, Rotation rotation) {
    var movement = client.user.meta().movement();
    movement.updateMovement(position, rotation);
    check.receiveMovement(client.user);
    movement.setVerifiedLastPosition(movement.position(), "test");
    if (client.user.meta().protocol().sendsClientTickEnd()) {
      client.receiveClientTickEnd();
    }
  }

  @Nested
  class CatchUp {
    private CheckStatistics statistics;
    private FeedbackTestClient client;
    private PlayerTime.PlayerTimeMeta timer;
    private long nextHeartbeat;
    private double stepZ = 0.21586;

    @BeforeEach
    void join() throws Exception {
      statistics = timerCheck.baseStatistics();
      client = new FeedbackTestClient(776); // 26.2
      timer = startTimer(client);
      nextHeartbeat = now - TimeUnit.MILLISECONDS.toNanos(10);
    }

    @AfterEach
    void disconnect() {
      client.close();
    }

    @Test
    void stationaryClientAtTwentyTicksPerSecondDoesNotFlag() {
      runTicks(100, TICK_NANOS);
      assertEquals(100, statistics.totalPasses());
      assertEquals(0, statistics.totalFails());
    }

    @Test
    void restoringAMinimizedClientKeepsTheOriginalTickSchedule() throws Exception {
      client.close();
      client = new FeedbackTestClient(777); // 26.3
      timer = startTimer(client);
      runTicks(4, TICK_NANOS);
      long start = now;

      // The frame at 140 ms owes two ticks, but processing queued packets stalls until 270 ms.
      handleRepliesAt(start + TimeUnit.MILLISECONDS.toNanos(140));
      handleRepliesAt(start + TimeUnit.MILLISECONDS.toNanos(270));
      sendTick();
      sendTick();
      assertEquals(start + TimeUnit.MILLISECONDS.toNanos(190), timer.limitToBeApplied);

      // Four ticks catch up in the next frame. At 10 FPS the following frames each send two
      // ticks, delivered 2.63 ms after the replies, well past the one-second credit window.
      for (int frame = 0; frame <= 30; frame++) {
        handleRepliesAt(start + TimeUnit.MILLISECONDS.toNanos(348 + 100L * frame));
        now += 2_630_000L;
        int ticks = frame == 0 ? 4 : 2;
        for (int tick = 0; tick < ticks; tick++) {
          sendTick();
        }
      }

      // On restore the 68th tick arrives exactly 3.4 seconds after the last foreground tick.
      handleRepliesAt(start + TimeUnit.MILLISECONDS.toNanos(3375));
      sendTick();
      handleRepliesAt(start + 68 * TICK_NANOS);
      sendTick();
      assertEquals(0, statistics.totalFails());
      assertTrue(client.teleports.isEmpty());
      assertEquals(now, timer.time);
      assertNextTickFlags();
    }

    @Test
    void partialCatchUpOnlyUsesTheRecoveredIntervalBeforeExpiry() {
      long start = now;
      handleRepliesAt(start + TimeUnit.MILLISECONDS.toNanos(270));
      sendTick();
      sendTick();
      handleRepliesAt(start + TimeUnit.MILLISECONDS.toNanos(350));
      assertEquals(start + TimeUnit.MILLISECONDS.toNanos(190), timer.time);

      // These two ticks took 80 ms, so only 20 ms of the 90 ms advance was recovered.
      sendTick();
      sendTick();
      runTicks(20, TICK_NANOS);
      assertEquals(TimeUnit.MILLISECONDS.toNanos(80), now - timer.time);

      // The remaining 70 ms has expired. The 80 ms gap and 49 ms tolerance cover only two ticks.
      sendTick();
      sendTick();
      assertEquals(0, statistics.totalFails());
      assertNextTickFlags();
    }

    @Test
    void delayedTicksWithoutAHeartbeatUseElapsedTimeOnlyOnce() {
      now += 9 * TICK_NANOS;
      for (int tick = 0; tick < 9; tick++) {
        client.receiveClientTickEnd();
      }
      assertEquals(9, statistics.totalPasses());
      assertNextTickFlags();
    }

    @Test
    void three450msStallsWhileHandlingPacketsDoNotFlagVanillaCatchUp() {
      for (int stall = 0; stall < 3; stall++) {
        stallWhileHandlingPackets(9);
        runTicks(39, TICK_NANOS);
      }
      assertEquals(150, statistics.totalProcessed());
      assertEquals(0, statistics.totalFails());
      assertTrue(client.teleports.isEmpty());
    }

    @Test
    void repeatedStallsFrom200To600msDoNotFlagVanillaOrHideSustainedSpeedup() {
      for (int missed = 4; missed <= 12; missed++) {
        stallWhileHandlingPackets(missed);
        runTicks(4, TICK_NANOS);
        assertEquals(0, statistics.totalFails(), "Missed ticks: " + missed);
      }
      assertTrue(client.teleports.isEmpty());
      assertSustainedTimerFlags(Math.round(TICK_NANOS / 1.05));
    }

    @Test
    void explicitFlyingPacketsCatchUpAfterAStallButStillFlagSpeedup() throws Exception {
      joinOnOneEight();
      runTicks(10, TICK_NANOS);
      stallWhileHandlingPackets(6);
      assertEquals(18, statistics.totalProcessed());
      assertEquals(0, statistics.totalFails());
      assertTrue(client.teleports.isEmpty());
      assertSustainedTimerFlags(Math.round(TICK_NANOS / 1.05));
    }

    @Test
    void walkingOnOneSixteenDoesNotPayTwiceForTicksAfterAStall() throws Exception {
      assertOneSixteenStall(0.21586);
    }

    @Test
    void smallStepsAfterTheSameStallUseTheSameClock() throws Exception {
      assertOneSixteenStall(0.065);
    }

    @Test
    void turningInPlaceAfterTheSameStallUsesTheSameClock() throws Exception {
      assertOneSixteenStall(0);
    }

    private void assertOneSixteenStall(double displacement) throws Exception {
      stepZ = displacement;
      warmUpOneSixteen();
      stallWhileHandlingPackets(6);
      assertEquals(18, statistics.totalProcessed());
      assertEquals(0, statistics.totalFails());
      assertTrue(client.teleports.isEmpty());
      assertSustainedTimerFlags(Math.round(TICK_NANOS / 1.05));
    }

    @Test
    void aGapWithRegularRepliesCannotBeSpentAsCatchUp() throws Exception {
      warmUpOneSixteen();
      // No movements for 350 ms, but every heartbeat was answered on schedule.
      for (int i = 0; i < 7; i++) handleRepliesAt(now + TICK_NANOS);
      assertNoSparseCatchUp();
    }

    @Test
    void delayedRepliesBeforeJoinConfirmationCannotCoverLaterTicks() throws Exception {
      warmUpOneSixteen();
      timer.gameJoinReceived = false;
      handleRepliesAt(now + 7 * TICK_NANOS);
      timer.gameJoinReceived = true;
      assertNoSparseCatchUp();
    }

    private void assertNoSparseCatchUp() {
      sendTick();
      flushHeartbeat();
      assertEquals(TimeUnit.MILLISECONDS.toNanos(110), now - timer.time);
      for (int i = 0; i < 3; i++) sendTick();
      assertEquals(0, statistics.totalFails());
      sendTick();
      assertEquals(1, statistics.totalFails(), "Only 110 ms and the 49 ms tolerance");
    }

    @Test
    void unrelatedFeedbackDoesNotCreateCatchUpBetweenRegularReplies() throws Exception {
      assertRecoveredTime(0, 2);
    }

    @Test
    void oneNanosecondShortOfATickCannotCoverAnotherTick() throws Exception {
      assertRecoveredTime(TICK_NANOS - 1, 2);
    }

    @Test
    void recoveringFiftyMillisecondsCoversExactlyOneMoreTick() throws Exception {
      assertRecoveredTime(TICK_NANOS, 3);
    }

    private void assertRecoveredTime(long delayedBy, int expectedTicks) throws Exception {
      warmUpOneSixteen();
      // Leave 51 ms on the clock. With 49 ms tolerance that covers exactly two ticks.
      nextHeartbeat = now - TimeUnit.MILLISECONDS.toNanos(1);
      long start = now;
      handleRepliesAt(start + TICK_NANOS + delayedBy);
      for (int i = 2; i <= 7; i++) handleRepliesAt(start + i * TICK_NANOS);
      // Another transaction completes the last heartbeat before the movement arrives.
      flushHeartbeat();
      sendTick();
      // Apply the latched limit through the next real heartbeat and its follow-up.
      check.sendHeartbeat(client.user, timer, now);
      assertFalse(client.receive(client.readFeedback()));
      flushHeartbeat();
      assertEquals(TimeUnit.MILLISECONDS.toNanos(51), now - timer.time);
      for (int i = 0; i < expectedTicks; i++) sendTick();
      assertEquals(0, statistics.totalFails());
      sendTick();
      assertEquals(1, statistics.totalFails());
    }

    @Test
    void sparseCatchUpUsesTheLatestReplyEvenWhileItsLimitIsDeferred() throws Exception {
      warmUpOneSixteen();
      // One omitted stationary tick leaves the clock one interval behind.
      handleRepliesAt(now + TICK_NANOS);
      runTicks(4, TICK_NANOS);
      long start = now;
      assertEquals(TICK_NANOS, start - timer.time);

      // A frame due at 50 ms stalls in packet processing. Replies for 90 through
      // 240 ms arrive at 290 ms, but only the 190 ms limit has been released.
      handleRepliesAt(start + TimeUnit.MILLISECONDS.toNanos(60));
      handleRepliesAt(start + TimeUnit.MILLISECONDS.toNanos(290));
      now += TimeUnit.MILLISECONDS.toNanos(12);
      sendTick();
      assertEquals(start + TimeUnit.MILLISECONDS.toNanos(190), timer.limitToBeApplied);
      handleRepliesAt(start + TimeUnit.MILLISECONDS.toNanos(310));
      for (int i = 0; i < 5; i++) sendTick();
      handleRepliesAt(start + 7 * TICK_NANOS);
      sendTick();
      assertEquals(0, statistics.totalFails());
      sendTick();
      assertEquals(1, statistics.totalFails(), "The deferred reply cannot pay for an eighth tick");
    }

    @Test
    void twoSparseTicksBeforeTheNextReplyKeepOnlyOneBatchOfCatchUp() throws Exception {
      warmUpOneSixteen();
      // Two ticks were already due when the client started processing packets.
      handleRepliesAt(now + 7 * TICK_NANOS);
      sendTick();
      sendTick();
      long limit = timer.limitToBeApplied;
      handleRepliesAt(now + TimeUnit.MILLISECONDS.toNanos(10));
      assertEquals(limit, timer.time);
      for (int i = 0; i < 5; i++) sendTick();
      assertEquals(0, statistics.totalFails());
      now += TimeUnit.MILLISECONDS.toNanos(40);
      sendTick();
      assertEquals(0, statistics.totalFails());
      sendTick();
      assertEquals(1, statistics.totalFails(), "A second movement must not duplicate the correction");
    }

    @Test
    void aBatchCannotCoverMoreThanTheObservedGap() throws Exception {
      warmUpOneSixteen();
      handleRepliesAt(now + 4 * TICK_NANOS);
      sendTick();
      long beforeReply = timer.time;
      flushHeartbeat();
      assertTrue(timer.time > beforeReply);
      for (int i = 0; i < 3; i++) sendTick();
      assertEquals(0, statistics.totalFails());
      sendTick();
      assertEquals(1, statistics.totalFails(), "No extra tick beyond the observed gap");
    }

    @Test
    void aSingleHeartbeatCannotCoverAnExtraLook() throws Exception {
      warmUpOneSixteen();
      now += 4 * TICK_NANOS;
      sendTick();
      acknowledgeLimit(client, now);
      client.user.meta().movement().updateMovement(0, 0, 0, 10, 0, false, true);
      check.receiveMovement(client.user);
      assertEquals(1, statistics.totalFails());
    }

    @Test
    void aLongSilenceAloneCannotCoverExtraTicks() throws Exception {
      warmUpOneSixteen();
      now += 12 * TICK_NANOS;
      sendTick();
      acknowledgeLimit(client, now);
      sendTick();
      assertEquals(1, statistics.totalFails());
    }

    @Test
    void feedbackBeyondTheLatestTickCannotFundABurst() throws Exception {
      warmUpOneSixteen();
      applyHeartbeat(client, 3);
      sendTick();
      assertEquals(1, statistics.totalFails());
    }

    private void warmUpOneSixteen() throws Exception {
      client.close();
      client = new FeedbackTestClient(754);
      timer = startTimer(client);
      runTicks(10, TICK_NANOS);
    }

    @Test
    void explicitFlyingCannotSpendMoreThanTheHeartbeatAdvance() throws Exception {
      joinOnOneEight();
      applyHeartbeat(client, 3);
      for (int i = 0; i < 3; i++) {
        sendTick();
      }
      assertEquals(3, statistics.totalPasses());
      sendTick();
      assertEquals(1, statistics.totalFails());
      assertTrue(client.user.meta().movement().invalidMovement);
    }

    @Test
    void riderLookClearsOneEightCatchUpBeforeDismount() throws Exception {
      joinOnOneEight();
      applyHeartbeat(client, 3);
      var movement = client.user.meta().movement();
      movement.restoreRecordedVehicle(new Entity(99, null, false));
      sendTick();
      movement.restoreRecordedVehicle(null);
      sendTick();
      assertEquals(1, statistics.totalProcessed());
      assertEquals(1, statistics.totalFails());
    }

    private void joinOnOneEight() throws Exception {
      client.close();
      client = new FeedbackTestClient(47);
      timer = startTimer(client);
    }

    private void sendTick() {
      if (client.protocol == 754) {
        // 1.16.5 sends position above 0.03 blocks or a look when only rotation changes.
        var movement = client.user.meta().movement();
        movement.setVerifiedLastPosition(movement.position(), "previous step");
        movement.updateMovement(0, 64, movement.positionZ + stepZ, movement.rotationYaw + 1, 0, stepZ != 0, stepZ == 0);
        check.receiveMovement(client.user);
      } else if (client.protocol == 47) {
        check.receiveMovement(client.user);
      } else {
        client.receiveClientTickEnd();
      }
    }

    private void stallWhileHandlingPackets(int missed) {
      // This frame already owed one tick when packet processing stalled.
      long frame = now + TICK_NANOS;
      handleRepliesAt(frame + missed * TICK_NANOS);
      sendTick();

      // The next frame processes another reply before running at most ten missed ticks.
      long beforeReply = timer.time;
      handleRepliesAt(now + TimeUnit.MILLISECONDS.toNanos(10));
      assertTrue(timer.time > beforeReply, "The acknowledgement must advance the timer");
      for (int i = 0; i < Math.min(missed, 10); i++) {
        sendTick();
      }

      // Resume on the original tick schedule.
      handleRepliesAt(frame + (missed + 1) * TICK_NANOS);
      sendTick();
    }

    @Test
    void sustainedFortyFiveMillisecondTicksStillFlag() {
      assertSustainedTimerFlags(TimeUnit.MILLISECONDS.toNanos(45));
    }

    @Test
    void sustainedDoubleSpeedStillFlags() {
      assertSustainedTimerFlags(TICK_NANOS / 2);
    }

    @Test
    void sustainedFivePercentSpeedupStillFlags() {
      assertSustainedTimerFlags(Math.round(TICK_NANOS / 1.05));
    }

    @Test
    void sustainedTwentyPercentSpeedupStillFlags() {
      assertSustainedTimerFlags(Math.round(TICK_NANOS / 1.2));
    }

    private void assertSustainedTimerFlags(long interval) {
      long processed = statistics.totalProcessed();
      long flags = statistics.totalFails();
      runTicks(100, interval);
      assertEquals(processed + 100, statistics.totalProcessed());
      assertTrue(statistics.totalFails() > flags + 1, "Sustained extra ticks must cause repeated flags");
      assertFalse(client.teleports.isEmpty());
    }

    private void runTicks(int ticks, long interval) {
      for (int i = 0; i < ticks; i++) {
        handleRepliesAt(now + interval);
        sendTick();
      }
    }

    private void flushHeartbeat() {
      Modules.feedback().synchronize(client.user, () -> {});
      assertFalse(client.receive(client.readFeedback()));
    }

    private void handleRepliesAt(long frameTime) {
      // Server heartbeats are 50 ms apart, sent 10 ms before a nominal tick with 20 ms RTT.
      now = frameTime;
      while (nextHeartbeat + TimeUnit.MILLISECONDS.toNanos(20) <= now) {
        check.sendHeartbeat(client.user, timer, nextHeartbeat);
        assertFalse(client.receive(client.readFeedback()));
        nextHeartbeat += TICK_NANOS;
      }
    }

    @Test
    void aLongStallAllowsAtMostTenCatchUpTicks() {
      applyHeartbeat(client, 15);
      for (int i = 0; i < 10; i++) {
        client.receiveClientTickEnd();
      }
      assertEquals(10, statistics.totalPasses());
      assertNextTickFlags();
    }

    @Test
    void aSingleSkippedTickCannotCoverTwoTicks() {
      applyHeartbeat(client, 1);
      client.receiveClientTickEnd();
      assertEquals(1, statistics.totalPasses());
      assertNextTickFlags();
    }

    @Test
    void fractionalHeartbeatAdjustmentOnlyOffsetsTheTimeActuallySkipped() {
      now += TimeUnit.MILLISECONDS.toNanos(45);
      acknowledgeLimit(client, now);
      client.receiveClientTickEnd();
      assertEquals(1, statistics.totalPasses());
      assertEquals(TimeUnit.MILLISECONDS.toNanos(5), timer.time - now);
      assertNextTickFlags();
    }

    @Test
    void onlyALeadBeyondFortyNineMillisecondsFlags() {
      now += TimeUnit.MILLISECONDS.toNanos(1);
      sendTick();
      assertEquals(MAX_LEAD_NANOS, timer.time - now);
      assertEquals(0, statistics.totalFails());

      now += TICK_NANOS - 1;
      sendTick();
      assertEquals(1, statistics.totalFails());
    }

    @Test
    void anExtraTickWithNoElapsedTimeStillFlags() {
      assertNextTickFlags();
    }

    @Test
    void splittingAClockAdvanceCannotIncreaseTheNumberOfAcceptedTicks() {
      // Check both sides of every tick boundary with the normal lead tolerance.
      long tolerance = MAX_LEAD_NANOS;
      int cases = 0;
      for (int ticks = 1; ticks <= 14; ticks++) {
        for (long offset = -1; offset <= 1; offset++) {
          long elapsed = ticks * TICK_NANOS - tolerance + offset;
          int allowed = (int) Math.min(10, (elapsed + tolerance) / TICK_NANOS);
          for (int split = 0; split <= 10; split++) {
            now += TimeUnit.SECONDS.toNanos(2);
            startTimer(client);
            long start = now;
            now += elapsed;
            acknowledgeLimit(client, start + elapsed * split / 10);
            acknowledgeLimit(client, now);

            long passes = statistics.totalPasses();
            for (int i = 0; i < allowed; i++) {
              client.receiveClientTickEnd();
            }
            assertEquals(passes + allowed, statistics.totalPasses());
            assertNextTickFlags();
            cases++;
          }
        }
      }
      assertEquals(462, cases);
    }

    @Test
    void everyAcceptedTickIsBackedByElapsedTimeAcrossIrregularFrames() {
      assertTicksBackedByElapsedTime();
    }

    @Test
    void sparseMovementOnIrregularFramesCannotGainExtraTicks() throws Exception {
      warmUpOneSixteen();
      assertTicksBackedByElapsedTime();
    }

    private void assertTicksBackedByElapsedTime() {
      SplittableRandom random = new SplittableRandom(303);
      long start = now;
      long tolerance = MAX_LEAD_NANOS;
      long accounted = 0;
      for (int frame = 0; frame < 512; frame++) {
        long elapsed = random.nextLong(1, 13 * TICK_NANOS);
        handleRepliesAt(now + elapsed);
        int ticks = (int) (elapsed / TICK_NANOS) + random.nextInt(3);
        for (int i = 0; i < ticks; i++) {
          long passes = statistics.totalPasses();
          long flags = statistics.totalFails();
          sendTick();
          accounted += TICK_NANOS;
          if (statistics.totalPasses() > passes) {
            assertTrue(accounted <= now - start + tolerance, "Excess game time at frame " + frame);
          } else {
            assertEquals(flags + 1, statistics.totalFails());
            // The existing violation path corrects the clock by 10 ms after a flag.
            accounted -= TimeUnit.MILLISECONDS.toNanos(10);
          }
          assertTrue(timer.time >= start + accounted, "Lost accounted time at frame " + frame);
        }
      }
      assertTrue(statistics.totalPasses() > 0);
      assertTrue(statistics.totalFails() > 0);
    }

    @Test
    void unusedCreditExpiresAfterOneSecond() {
      applyHeartbeat(client, 8);
      runTicks(20, TICK_NANOS);
      assertEquals(20, statistics.totalPasses());
      assertNextTickFlags();
    }

    @Test
    void aLaterHeartbeatCannotReviveExpiredCredit() {
      applyHeartbeat(client, 8);
      runTicks(40, TICK_NANOS);
      assertEquals(40, statistics.totalPasses());
      applyHeartbeat(client, 1);
      client.receiveClientTickEnd();
      assertEquals(41, statistics.totalPasses());
      assertNextTickFlags();
    }

    @Test
    void aLateReplyMustCheckExpiryEvenWhenNoTicksArrivedInBetween() {
      applyHeartbeat(client, 8);
      long nextLimit = now + TICK_NANOS;
      now += 40 * TICK_NANOS;
      acknowledgeLimit(client, nextLimit);
      for (int i = 0; i < 40; i++) {
        client.receiveClientTickEnd();
      }
      assertEquals(40, statistics.totalPasses());
      assertNextTickFlags();
    }

    @Test
    void aSecondAdjustmentNeitherExtendsTheFirstNorExpiresWithIt() {
      applyHeartbeat(client, 8);
      runTicks(18, TICK_NANOS);
      applyHeartbeat(client, 1);
      client.receiveClientTickEnd(); // Use 50 ms from the older advance first.
      runTicks(1, TICK_NANOS);
      // The remaining 350 ms expired. The new 50 ms adjustment is only one tick old.
      client.receiveClientTickEnd();
      assertEquals(0, statistics.totalFails());
      assertNextTickFlags();
    }

    @Test
    void aNewStallAfterIdleGetsItsOwnCatchUpWindow() throws Exception {
      warmUpOneSixteen();
      long start = now;
      handleRepliesAt(start + 7 * TICK_NANOS);
      sendTick();
      handleRepliesAt(now + TimeUnit.MILLISECONDS.toNanos(10));
      // The first adjustment was made at 360 ms. Resume normal ticks up to 950 ms.
      handleRepliesAt(start + 8 * TICK_NANOS);
      sendTick();
      runTicks(11, TICK_NANOS);

      // Stall in packet processing again. The older adjustment expires at 1360 ms,
      // just as the client sends the seven remaining ticks due since 950 ms.
      handleRepliesAt(start + 26 * TICK_NANOS);
      sendTick();
      handleRepliesAt(now + TimeUnit.MILLISECONDS.toNanos(10));
      handleRepliesAt(now + TICK_NANOS);
      for (int i = 0; i < 7; i++) sendTick();
      assertEquals(0, statistics.totalFails());
      assertSustainedTimerFlags(Math.round(TICK_NANOS / 1.05));
    }

    @Test
    void heartbeatBeforeJoinConfirmationDoesNotGrantCatchUp() {
      timer.gameJoinReceived = false;
      applyHeartbeat(client, 8);
      timer.gameJoinReceived = true;
      assertNextTickFlags();
    }

    @Test
    void firstHeartbeatDoesNotTreatTheUninitializedClockAsAStall() {
      timer.time = -1;
      acknowledgeLimit(client, now);
      assertNextTickFlags();
    }

    @Test
    void firstTeleportDoesNotChargeATickAlreadyDueBeforeLogin() throws Exception {
      loginBeforeFirstTick();
      // The client had already scheduled two ticks when it processed login and the teleport.
      now += TimeUnit.MILLISECONDS.toNanos(20);
      client.user.meta().movement().activeTick(TELEPORT);
      sendTick();
      sendTick();

      assertEquals(0, statistics.totalFails());
      assertEquals(1, statistics.totalPasses());
      assertNextTickFlags();
    }

    @Test
    void firstTeleportAfterLoginAllowsTenOwedTicksButNoExtraTick() throws Exception {
      loginBeforeFirstTick();
      long start = now;
      stallDuringTeleport(1, 10);
      assertEquals(0, statistics.totalFails());
      assertEquals(10, statistics.totalPasses());
      assertTrue(client.teleports.isEmpty());
      assertEquals(start + 11 * TICK_NANOS, timer.time);

      handleRepliesAt(start + 12 * TICK_NANOS);
      sendTick();
      assertEquals(now, timer.time);
      assertNextTickFlags();
    }

    @Test
    void shorterLoginStallPreservesTheFortyNineMillisecondBoundary() throws Exception {
      loginBeforeFirstTick();
      long start = now;
      stallDuringTeleport(1, 4);
      assertEquals(0, statistics.totalFails());
      assertEquals(4, statistics.totalPasses());
      assertEquals(start + 5 * TICK_NANOS, timer.time);

      handleRepliesAt(start + 6 * TICK_NANOS);
      sendTick();
      now += TICK_NANOS - MAX_LEAD_NANOS;
      sendTick();
      assertEquals(MAX_LEAD_NANOS, timer.time - now);
      assertEquals(0, statistics.totalFails());
      now += TICK_NANOS - 1;
      assertNextTickFlags();
    }

    private void loginBeforeFirstTick() throws Exception {
      client.close();
      client = new FeedbackTestClient(777); // 26.3
      timer = metaOf(client);
      timer.queuedLimit = now;
      timer.limitToBeApplied = now;
      nextHeartbeat = now + TimeUnit.MILLISECONDS.toNanos(40);
      linkMovementTickEnd();
      var login = WirePackets.createPlayPacket(PacketType.Server.LOGIN, client.protocol);
      var sent = PacketEventBus.dispatch(new PacketSendEvent(client.user, login));
      assertFalse(timer.gameJoinReceived);
      assertFalse(client.receive(NativeFeedbackTestSupport.acknowledgement(client.user, sent.getLast())));
      assertTrue(timer.gameJoinReceived);
    }

    @Test
    void teleportDuringPacketProcessingKeepsTheOriginalTickSchedule() throws Exception {
      joinWithTeleports();
      long start = now;
      stallDuringTeleport(1, 10);
      assertEquals(0, statistics.totalFails());
      assertTrue(client.teleports.isEmpty());
      assertEquals(20, statistics.totalPasses());
      assertEquals(start + 11 * TICK_NANOS, timer.time);

      handleRepliesAt(start + 12 * TICK_NANOS);
      sendTick();
      assertEquals(now, timer.time);
      assertNextTickFlags();
    }

    @Test
    void secondTickBeforeTheHeartbeatStillCountsAfterTeleport() throws Exception {
      joinWithTeleports();
      long start = now;
      stallDuringTeleport(2, 9);
      assertEquals(0, statistics.totalFails());
      assertEquals(start + 11 * TICK_NANOS, timer.time);
      assertSustainedTimerFlags(Math.round(TICK_NANOS / 1.05));
    }

    @Test
    void repeatedTeleportsDoNotHideFivePercentSpeedup() throws Exception {
      joinWithTeleports();
      long processed = statistics.totalProcessed();
      long interval = Math.round(TICK_NANOS / 1.05);
      for (int tick = 1; tick <= 100; tick++) {
        handleRepliesAt(now + interval);
        if (tick % 20 == 0) {
          client.user.meta().movement().activeTick(TELEPORT);
        }
        sendTick();
      }
      assertEquals(processed + 95, statistics.totalProcessed());
      assertTrue(statistics.totalFails() > 1);
      assertFalse(client.teleports.isEmpty());
    }

    @Test
    void teleportKeepsTheFortyNineMillisecondLeadBoundary() throws Exception {
      joinWithTeleports();
      now += TICK_NANOS - MAX_LEAD_NANOS;
      client.user.meta().movement().activeTick(TELEPORT);
      sendTick();
      now += TICK_NANOS;
      sendTick();
      assertEquals(MAX_LEAD_NANOS, timer.time - now);
      assertEquals(0, statistics.totalFails());

      now += TICK_NANOS - 1;
      assertNextTickFlags();
    }

    @Test
    void consecutiveTeleportTicksCannotCarryOldCreditIntoTheNextTick() throws Exception {
      joinWithTeleports();
      applyHeartbeat(client, 8);
      for (int tick = 0; tick < 2; tick++) {
        client.user.meta().movement().activeTick(TELEPORT);
        sendTick();
        now += TICK_NANOS;
      }
      sendTick();
      assertEquals(0, statistics.totalFails());
      assertEquals(now, timer.time);
      assertNextTickFlags();
    }

    private void joinWithTeleports() throws Exception {
      client.close();
      client = new FeedbackTestClient(774); // 1.21.11
      timer = startTimer(client);
      linkMovementTickEnd();
      runTicks(10, TICK_NANOS);
    }

    private void stallDuringTeleport(int firstFrameTicks, int owedTicks) {
      long start = now;
      // The client determines the frame's tick count before processing the teleport and pings.
      handleRepliesAt(start + firstFrameTicks * TICK_NANOS);
      client.user.meta().movement().applyTeleportMovement(
        new PositionMoveRotation(new Position(1, 64, 0), Motion.newEmpty(), new Rotation(0, 0)), false);
      long resume = now + owedTicks * TICK_NANOS;
      handleRepliesAt(resume);
      for (int tick = 0; tick < firstFrameTicks; tick++) {
        sendTick();
      }

      // The next reply applies the deferred limit before the remaining ticks run.
      handleRepliesAt(resume + TimeUnit.MILLISECONDS.toNanos(10));
      assertEquals(resume - TimeUnit.MILLISECONDS.toNanos(110), timer.time);
      for (int tick = 0; tick < owedTicks; tick++) {
        sendTick();
      }
    }

    @Test
    void teleportClearsUnspentCatchUp() throws Exception {
      linkMovementTickEnd();
      applyHeartbeat(client, 8);
      client.user.meta().movement().activeTick(TELEPORT);
      client.receiveClientTickEnd();
      assertEquals(0, statistics.totalProcessed());
      assertNextTickFlags();
    }

    @Test
    void delayedHeartbeatCannotTurnTimeOnTheDeathScreenIntoCatchUp() throws Exception {
      feedback.linker.linkSubscriptionsIn(new MetadataTracker());
      assertFalse(client.receive(client.sendHealthMetadata(0)));
      now += 8 * TICK_NANOS;
      timer.queuedLimit = now;
      client.receiveClientTickEnd();
      assertEquals(0, statistics.totalProcessed());
      assertFalse(client.receive(client.sendHealthMetadata(20)));
      // A limit recorded while dead may be applied only after the client has respawned.
      client.receiveClientTickEnd();
      assertEquals(1, statistics.totalPasses());
      acknowledgeLimit(client, timer.queuedLimit);
      assertNextTickFlags();
    }

    @Test
    void creativeTicksDoNotGrantCreditInSurvival() {
      assertExcludedTicksDoNotGrantCredit(GameMode.CREATIVE);
    }

    @Test
    void spectatorTicksDoNotGrantCreditInSurvival() {
      assertExcludedTicksDoNotGrantCredit(GameMode.SPECTATOR);
    }

    private void assertExcludedTicksDoNotGrantCredit(GameMode mode) {
      client.user.meta().abilities().setGameMode(mode);
      runTicks(20, TICK_NANOS);
      assertEquals(0, statistics.totalProcessed());
      client.user.meta().abilities().setGameMode(GameMode.SURVIVAL);
      // With the applied heartbeat 160 ms behind, four ticks fit but a fifth must flag.
      for (int tick = 0; tick < 4; tick++) {
        client.receiveClientTickEnd();
      }
      assertEquals(TimeUnit.MILLISECONDS.toNanos(40), timer.time - now);
      assertEquals(4, statistics.totalPasses());
      assertNextTickFlags();
    }

    private void assertNextTickFlags() {
      long flags = statistics.totalFails();
      client.receiveClientTickEnd();
      assertEquals(flags + 1, statistics.totalFails());
    }

    private void applyHeartbeat(FeedbackTestClient target, int skippedTicks) {
      assertEquals(now, metaOf(target).time);
      now += skippedTicks * TICK_NANOS;
      nextHeartbeat = now + TICK_NANOS;
      acknowledgeLimit(target, now);
    }

    private void acknowledgeLimit(FeedbackTestClient target, long limit) {
      var clock = metaOf(target);
      // Isolate the adjustment size. Only the acknowledgement after the heartbeat applies it.
      clock.limitToBeApplied = limit;
      check.sendHeartbeat(target.user, clock, now);
      assertFalse(target.receive(target.readFeedback()));
      Modules.feedback().synchronize(target.user, () -> {});
      assertFalse(target.receive(target.readFeedback()));
      assertEquals(limit, clock.time);
    }

    @Test
    void legacyMovementRetainsItsExistingLimitAfterAHeartbeat() throws Exception {
      try (var legacy = new FeedbackTestClient(767)) {
        startTimer(legacy);
        applyHeartbeat(legacy, 1);
        check.receiveMovement(legacy.user);
        assertEquals(1, statistics.totalFails());
      }
    }

    private PlayerTime.PlayerTimeMeta startTimer(FeedbackTestClient target) {
      target.user.meta().movement().setVerifiedLastPosition(new Position(0, 64, 0), "stationary");
      var clock = metaOf(target);
      clock.gameJoinReceived = true;
      clock.time = now;
      clock.limitToBeApplied = now;
      clock.queuedLimit = now;
      return clock;
    }
  }

  private static PlayerTime.PlayerTimeMeta metaOf(FeedbackTestClient client) {
    return (PlayerTime.PlayerTimeMeta) client.user.checkMetadata(PlayerTime.PlayerTimeMeta.class);
  }

  private static Field field(Class<?> owner, String name) throws NoSuchFieldException {
    Field field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }

  private static void setField(Class<?> owner, Object object, String name, Object value) throws ReflectiveOperationException {
    field(owner, name).set(object, value);
  }
}

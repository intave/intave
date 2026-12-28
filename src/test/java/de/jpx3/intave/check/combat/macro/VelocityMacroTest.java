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

package de.jpx3.intave.check.combat.macro;

import de.jpx3.intave.check.MacroTestSupport;
import de.jpx3.intave.check.combat.Macro;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.feedback.FeedbackOptions;
import de.jpx3.intave.module.feedback.FeedbackTestClient;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.feedback.analysis.*;
import de.jpx3.intave.module.linker.bukkit.OneBukkitEventForOne;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.mutable.MutableEntityVelocityPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerInputPacket;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.Motion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static de.jpx3.intave.module.feedback.analysis.FeedbackPosition.*;
import static de.jpx3.intave.module.feedback.analysis.FeedbackStatus.*;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES;
import static org.junit.jupiter.api.Assertions.*;

final class VelocityMacroTest extends MacroTestSupport {
  private static final long TICK_NANOS = TimeUnit.MILLISECONDS.toNanos(50);
  private long now = TimeUnit.SECONDS.toNanos(10);

  @Nested
  class VelocityBundles {
    private final List<Violation> violations = new ArrayList<>();
    private long sequence;

    private void join(FeedbackTestClient client) {
      new VelocityDelay(client.user, macro, violations::add).on(client.bukkitJoin());
    }

    @Test
    void playerJoinRoutesTheThirdHitToTheProcessorEvenWithDebugOff() throws Exception {
      var listeners = new OneBukkitEventForOne<VelocityDelay, VelocityDelay>(user -> new VelocityDelay(user, macro));
      try (var client = new FeedbackTestClient(777)) {
        var event = client.bukkitJoin();
        listeners.apply(event, part -> part.on(event));
        var reports = modules.captureReports();
        long delay = TimeUnit.MILLISECONDS.toNanos(80);
        bundle(client, now, delay);
        assertTrue(client.messages.isEmpty());

        client.debugFeedback = true;
        bundle(client, now + TimeUnit.SECONDS.toNanos(1), delay);
        assertEquals(1, client.messages.size());
        assertTrue(client.messages.getFirst().contains("80.00 ms"));
        assertTrue(client.messages.getFirst().contains("2/3"));
        assertEquals(0, reports.size());

        client.debugFeedback = false;
        bundle(client, now + TimeUnit.SECONDS.toNanos(2), delay);
        assertEquals(1, reports.size());
        assertEquals(1, client.messages.size());
      }
    }

    @Test
    void flagsOnlyTheThirdIncreaseOverFiftyMillisAndConsumesThoseHits() throws Exception {
      try (var client = new FeedbackTestClient(777)) {
        join(client);
        long start = now;
        bundle(client, start, TICK_NANOS + 1);
        bundle(client, start + TimeUnit.SECONDS.toNanos(10), TICK_NANOS);
        bundle(client, start + TimeUnit.SECONDS.toNanos(30), TimeUnit.MILLISECONDS.toNanos(65));
        assertTrue(violations.isEmpty());

        bundle(client, start + TimeUnit.SECONDS.toNanos(60), TimeUnit.MILLISECONDS.toNanos(80));
        assertEquals(1, violations.size());
        var violation = violations.getFirst();
        assertEquals(Macro.class, violation.checkClass());
        assertEquals("statistics", violation.threshold());
        assertEquals("is lagging packet-aligned", violation.message());
        assertEquals("RTT +80.00 ms", violation.details());
        assertTrue(violation.flagSet(DISPLAY_IN_ALL_VERBOSE_MODES));
        assertEquals(client.user.id(), violation.playerId());
        assertEquals(3, violation.addedViolationPoints());
        assertEquals(List.of("RTT delta 1", "RTT delta 2", "RTT delta 3"), List.copyOf(violation.granular().keySet()));
        assertEquals(List.of("+50.00 ms", "+65.00 ms", "+80.00 ms"), List.copyOf(violation.granular().values()));

        bundle(client, start + TimeUnit.SECONDS.toNanos(61), TICK_NANOS + 1);
        bundle(client, start + TimeUnit.SECONDS.toNanos(62), TICK_NANOS + 1);
        assertEquals(1, violations.size());
      }
    }

    @Test
    void ignoresFeedbackAfterMacroIsDisabled() throws Exception {
      try (var client = new FeedbackTestClient(777)) {
        join(client);
        client.debugFeedback = true;
        bundle(client, now, TICK_NANOS + 1);
        bundle(client, now + TimeUnit.SECONDS.toNanos(1), TICK_NANOS + 1);
        assertTrue(checks.setEnabled(macro, false));
        bundle(client, now + TimeUnit.SECONDS.toNanos(2), TICK_NANOS + 1);
        assertTrue(violations.isEmpty());
        assertEquals(2, client.messages.size());
      }
    }

    @Test
    void expiresOnlyOldHitsAndKeepsConnectionsSeparate() throws Exception {
      try (var client = new FeedbackTestClient(777); var other = new FeedbackTestClient(777)) {
        join(client);
        join(other);
        bundle(client, now, TimeUnit.MILLISECONDS.toNanos(91));
        bundle(client, now + TimeUnit.SECONDS.toNanos(20), TimeUnit.MILLISECONDS.toNanos(61));
        bundle(other, now + TimeUnit.SECONDS.toNanos(30), TICK_NANOS + 1);
        bundle(client, now + TimeUnit.SECONDS.toNanos(60) + 1, TICK_NANOS + 1);
        assertTrue(violations.isEmpty());
        bundle(client, now + TimeUnit.SECONDS.toNanos(61), TICK_NANOS + 1);
        assertEquals(1, violations.size());
        assertEquals(client.user.id(), violations.getFirst().playerId());
        assertEquals(List.of("+61.00 ms", "+50.00 ms", "+50.00 ms"), List.copyOf(violations.getFirst().granular().values()));
      }
    }

    @Test
    void ignoresMissingAndUnrelatedRepliesAndDelaysAfterVelocity() throws Exception {
      try (var client = new FeedbackTestClient(777)) {
        join(client);
        bundle(client, now, TICK_NANOS + 1);
        bundle(client, now + TimeUnit.SECONDS.toNanos(1), TICK_NANOS + 1);
        int self = client.user.entityId();
        var source = velocity(client, self);
        var next = velocity(client, self);
        var stream = client.user.meta().connection().feedback();
        long sent = now + TimeUnit.SECONDS.toNanos(2);
        reply(stream, source, PRE_BUNDLE, sent, sent + 1, EMULATED);
        reply(stream, source, BEFORE, sent, sent + 2 * TICK_NANOS, ACKNOWLEDGED);
        sent += TimeUnit.SECONDS.toNanos(1);
        reply(stream, source, PRE_BUNDLE, sent, sent + 1, ACKNOWLEDGED);
        reply(stream, next, BEFORE, sent, sent + 2 * TICK_NANOS, ACKNOWLEDGED);
        sent += TimeUnit.SECONDS.toNanos(1);
        reply(stream, next, PRE_BUNDLE, sent, sent + 1, ACKNOWLEDGED);
        reply(stream, next, BEFORE, sent, sent + 2, ACKNOWLEDGED);
        reply(stream, next, AFTER, sent, sent + 2 * TICK_NANOS, ACKNOWLEDGED);
        sent += TimeUnit.SECONDS.toNanos(1);
        var other = velocity(client, self + 1);
        reply(stream, other, PRE_BUNDLE, sent, sent + 1, ACKNOWLEDGED);
        reply(stream, other, BEFORE, sent, sent + 2 * TICK_NANOS, ACKNOWLEDGED);
        assertTrue(violations.isEmpty());
        bundle(client, now + TimeUnit.SECONDS.toNanos(6), TICK_NANOS + 1);
        assertEquals(1, violations.size());
      }
    }

    private FeedbackSource velocity(FeedbackTestClient client, int entityId) {
      MutableEntityVelocityPacket packet = WirePackets.createPlayPacket(PacketType.Server.ENTITY_VELOCITY, client.protocol);
      packet.setEntityId(entityId);
      packet.setMotion(new Motion(0.1, 0.3, -0.2));
      return new FeedbackSource(sequence++, packet, true, null);
    }

    private void bundle(FeedbackTestClient client, long arrival, long delta) {
      var stream = client.user.meta().connection().feedback();
      var source = velocity(client, client.user.entityId());
      // The outside request was sent earlier. The raw reply gap exceeds the RTT change by 5 ms.
      long sent = arrival - TimeUnit.MILLISECONDS.toNanos(120) - delta;
      long spacing = TimeUnit.MILLISECONDS.toNanos(5);
      reply(stream, source, PRE_BUNDLE, sent - spacing, arrival - delta - spacing, ACKNOWLEDGED);
      reply(stream, source, BEFORE, sent, arrival, ACKNOWLEDGED);
      reply(stream, source, AFTER, sent, arrival + 1, ACKNOWLEDGED);
    }

    private void reply(FeedbackStream stream, FeedbackSource source, FeedbackPosition position,
                       long sent, long arrival, FeedbackStatus status) {
      var event = new FeedbackEvent(sequence++, 0, sent, FeedbackTransport.PING, position, source, 0);
      stream.resolved(event, status, arrival, 0);
    }
  }

  @Nested
  class VelocityJumps {
    private final List<Violation> violations = new ArrayList<>();
    private FeedbackTestClient client;
    private int self;

    @BeforeEach
    void join() throws Exception {
      client = new FeedbackTestClient(777);
      self = client.user.entityId();
      var jump = new VelocityJump(client.user, macro, () -> now, violations::add);
      modules.linker.linkSubscriptionsIn(jump);
      jump.on(client.bukkitJoin());
    }

    @AfterEach
    void disconnect() {
      client.close();
    }

    @Test
    void thirdOneTickTapWithinSixtySecondsFlagsOnceInEitherPacketOrder() {
      velocityTap();
      now += TimeUnit.SECONDS.toNanos(30);
      input(true);
      velocity(self);
      velocity(self);
      client.receiveClientTickEnd();
      input(false);
      client.receiveClientTickEnd();
      client.receiveClientTickEnd();
      assertTrue(violations.isEmpty());

      now += TimeUnit.SECONDS.toNanos(30);
      velocity(self);
      input(true);
      client.receiveClientTickEnd();
      assertTrue(violations.isEmpty());
      input(false);
      client.receiveClientTickEnd();
      assertEquals(1, violations.size());
      var violation = violations.getFirst();
      assertEquals(Macro.class, violation.checkClass());
      assertEquals(client.user.id(), violation.playerId());
      assertEquals("statistics", violation.threshold());
      assertTrue(violation.flagSet(DISPLAY_IN_ALL_VERBOSE_MODES));
      assertEquals(3, violation.addedViolationPoints());

      velocityTap();
      velocityTap();
      assertEquals(1, violations.size());
      velocityTap();
      assertEquals(2, violations.size());
    }

    @Test
    void expiresOnlyTapsOlderThanSixtySeconds() {
      velocityTap();
      now += TimeUnit.SECONDS.toNanos(20);
      velocityTap();
      now += TimeUnit.SECONDS.toNanos(40) + 1;
      velocityTap();
      assertTrue(violations.isEmpty());

      now += TimeUnit.SECONDS.toNanos(1);
      velocityTap();
      assertEquals(1, violations.size());
    }

    @Test
    void heldJumpSilentTickAndLateReleaseDoNotMatch() {
      velocityTap();
      velocityTap();

      input(true);
      client.receiveClientTickEnd();
      velocity(self);
      client.receiveClientTickEnd();
      input(false);
      client.receiveClientTickEnd();

      velocity(self);
      input(true);
      client.receiveClientTickEnd();
      client.receiveClientTickEnd();
      input(false);
      client.receiveClientTickEnd();

      velocity(self);
      client.receiveClientTickEnd();
      input(true);
      client.receiveClientTickEnd();
      input(false);
      client.receiveClientTickEnd();
      assertTrue(violations.isEmpty());
    }

    @Test
    void ignoresOtherEntitiesAndEmulatedVelocityAcknowledgements() {
      velocityTap();
      velocityTap();

      velocity(self + 1);
      input(true);
      client.receiveClientTickEnd();
      input(false);
      client.receiveClientTickEnd();

      var late = beforeVelocity(self);
      assertFalse(client.receive(NativeFeedbackTestSupport.queueAcknowledgement(client.user, () -> {})));
      client.receive(late);
      input(true);
      client.receiveClientTickEnd();
      input(false);
      client.receiveClientTickEnd();
      assertTrue(violations.isEmpty());
    }

    @Test
    void loadBetweenPressAndReleaseDiscardsTheTap() {
      velocityTap();
      velocityTap();

      velocity(self);
      input(true);
      client.receiveClientTickEnd();
      var loaded = WirePackets.createPlayPacket(PacketType.Client.PLAYER_LOADED, client.protocol);
      assertTrue(client.receive(new PacketReceiveEvent(client.user, loaded)));
      input(false);
      client.receiveClientTickEnd();
      assertTrue(violations.isEmpty());

      velocityTap();
      assertEquals(1, violations.size());
    }

    private void velocityTap() {
      velocity(self);
      input(true);
      client.receiveClientTickEnd();
      input(false);
      client.receiveClientTickEnd();
    }

    private void input(boolean jump) {
      MutablePlayerInputPacket packet = WirePackets.createPlayPacket(PacketType.Client.PLAYER_INPUT, client.protocol);
      packet.setJumping(jump);
      assertTrue(client.receive(new PacketReceiveEvent(client.user, packet)));
    }

    private void velocity(int entityId) {
      assertFalse(client.receive(beforeVelocity(entityId)));
    }

    private PacketReceiveEvent beforeVelocity(int entityId) {
      MutableEntityVelocityPacket packet = WirePackets.createPlayPacket(PacketType.Server.ENTITY_VELOCITY, client.protocol);
      packet.setEntityId(entityId);
      packet.setMotion(new Motion(0.1, 0.3, -0.2));
      var event = new PacketSendEvent(client.user, packet);
      Modules.feedback().doubleSynchronize(client.user, event, () -> {}, () -> {}, FeedbackOptions.COMPARE_BUNDLE);
      assertFalse(client.receive(client.readFeedback()));
      assertFalse(client.receive(NativeFeedbackTestSupport.acknowledgement(client.user, event.sendBefore().get(0))));
      return NativeFeedbackTestSupport.acknowledgement(client.user, event.sendAfter().get(0));
    }
  }
}

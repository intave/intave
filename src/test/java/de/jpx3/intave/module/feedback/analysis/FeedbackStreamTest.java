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

package de.jpx3.intave.module.feedback.analysis;

import com.google.common.io.ByteStreams;
import de.jpx3.intave.module.feedback.FeedbackQueue;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.user.storage.FeedbackAnalysisStorage;
import de.jpx3.intave.user.storage.LatencyStorage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static de.jpx3.intave.module.feedback.FeedbackOptions.*;
import static de.jpx3.intave.module.feedback.analysis.FeedbackPosition.*;
import static de.jpx3.intave.module.feedback.analysis.FeedbackStatus.*;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static org.junit.jupiter.api.Assertions.*;

final class FeedbackStreamTest {
  private final FeedbackStream stream = new FeedbackStream(new FeedbackQueue(), () -> false);

  @Test
  void windowSeparatesRoundTripChangeFromReplyGapAndShowsRecovery() {
    var windows = new ArrayList<FeedbackWindow>();
    stream.onWindow(ENTITY_VELOCITY, 2, 2, windows::add);
    var motion = source(10, ENTITY_VELOCITY);
    reply(context(9, 50, null, STANDALONE, 0), 81, 3);
    reply(context(10, 100, motion, BEFORE, 0), 130.25, 4);
    reply(context(11, 102, motion, AFTER, 0), 232.25, 6);
    assertTrue(windows.isEmpty());
    reply(context(12, 150, null, STANDALONE, 0), 232.5, 6);
    assertEquals(1, windows.size());
    var window = windows.get(0);
    var before = window.previous().get(1);
    var after = window.following().get(0);
    assertSame(after, window.anchor());
    assertEquals(31.0, window.previous().get(0).rttMillis());
    assertEquals(30.25, before.rttMillis());
    assertEquals(130.25, after.rttMillis());
    assertEquals(100.0, after.rttMillis() - before.rttMillis());
    assertEquals(102_000_000L, after.receivedNanos() - before.receivedNanos());
    assertEquals(2, after.clientTick() - before.clientTick());
    assertEquals(82.5, window.following().get(1).rttMillis());
    assertEquals(30.625, window.previous().medianRtt());
    assertEquals(130.25, window.following().maxRtt());
    assertThrows(UnsupportedOperationException.class, () -> window.previous().clear());
  }

  @Test
  void outsideProbeIsAWindowNeighborAndDoesNotChangeTheLatencyProfile() {
    var windows = new ArrayList<FeedbackWindow>();
    stream.onWindow(ENTITY_VELOCITY, 2, 1, windows::add);
    var velocity = source(3, ENTITY_VELOCITY);
    reply(context(3, 10, velocity, PRE_BUNDLE, 0), 30, 2);
    reply(context(4, 12, velocity, BEFORE, 0), 132, 4);
    reply(context(5, 13, velocity, AFTER, 0), 134, 4);
    assertEquals(1, windows.size());
    var window = windows.get(0);
    assertEquals(List.of(3L, 4L), sequences(window.previous()));
    assertEquals(AFTER, window.anchor().position());
    var outside = window.previous().get(0);
    var before = window.previous().get(1);
    assertEquals(100.0, before.rttMillis() - outside.rttMillis());
    assertEquals(1.0, window.anchor().rttMillis() - before.rttMillis());
    assertEquals(120, stream.latency().generalLatency());
  }

  @Test
  void overlappingWindowsSelectOnlyAnchorsAndKeepIndependentHistory() {
    var windows = new ArrayList<FeedbackWindow>();
    var velocityOnly = new ArrayList<FeedbackWindow>();
    var near = new ArrayList<FeedbackResult>();
    stream.observe().source(ENTITY_VELOCITY, EXPLOSION).window(2, 3).subscribe(windows::add);
    stream.observe().filter(FeedbackEvent::entityNear).subscribe(near::add);
    stream.onWindow(ENTITY_VELOCITY, 1, 0, velocityOnly::add);
    var first = source(0, ENTITY_VELOCITY);
    reply(context(0, 0, first, BEFORE, 0), 10, 1);
    reply(context(1, 1, first, AFTER, 0), 15, 1);
    reply(context(2, 2, source(2, EXPLOSION), AFTER, TRACER_ENTITY_IS_NEAR), 22, 1);
    assertEquals(1, velocityOnly.size());
    assertTrue(velocityOnly.get(0).following().isEmpty());
    assertEquals(1, near.size());
    assertEquals(EXPLOSION, near.get(0).source());
    for (int i = 3; i < 80; i++) reply(context(i, i, null, STANDALONE, 0), i + 25, 2);
    assertEquals(2, windows.size());
    assertEquals(List.of(0L), sequences(windows.get(0).previous()));
    assertEquals(List.of(1L, 2L, 3L), sequences(windows.get(0).following()));
    assertEquals(List.of(0L, 1L), sequences(windows.get(1).previous()));
    assertEquals(List.of(2L, 3L, 4L), sequences(windows.get(1).following()));
    assertThrows(IllegalArgumentException.class, () -> stream.onWindow(EXPLOSION, -1, 1, windows::add));
  }

  @Test
  void emulationIsOptInAndNeverContributesToTiming() {
    var windows = new ArrayList<FeedbackWindow>();
    var measured = new ArrayList<FeedbackResult>();
    stream.onReply(measured::add);
    stream.observe().source(ENTITY_VELOCITY).includeEmulated().window(1, 2).subscribe(windows::add);
    var motion = source(1, ENTITY_VELOCITY);
    stream.resolved(context(1, 0, motion, BEFORE, 0), EMULATED, 99_000_000L, 3);
    stream.resolved(context(2, 10, motion, AFTER, 0), EMULATED, 99_000_000L, 3);
    reply(context(3, 60, null, STANDALONE, 0), 99, 3);
    assertEquals(1, measured.size());
    assertEquals(1, windows.size());
    var window = windows.get(0);
    assertEquals(EMULATED, window.anchor().status());
    assertTrue(Double.isNaN(window.previous().medianRtt()));
    assertEquals(39, window.following().medianRtt());
    assertEquals(39, window.following().maxRtt());
    assertEquals(39, stream.latency().generalLatency());
  }

  @Test
  void subscribingAndClosingDuringDeliveryDoesNotAffectOtherListeners() {
    var calls = new ArrayList<String>();
    FeedbackSubscription[] self = new FeedbackSubscription[1];
    self[0] = stream.onReply(result -> {
      calls.add("first");
      self[0].close();
      stream.onReply(next -> calls.add("late"));
    });
    var broken = stream.observe().filter(context -> { throw new IllegalStateException("test failure"); })
      .subscribe(result -> fail("throwing filter must not forward the result"));
    var other = stream.onReply(result -> calls.add("other"));
    reply(context(0, 0, null, STANDALONE, 0), 50, 1);
    broken.close();
    self[0].close();
    reply(context(1, 1, null, STANDALONE, 0), 51, 2);
    other.close();
    reply(context(2, 2, null, STANDALONE, 0), 52, 3);
    assertEquals(List.of("first", "other", "other", "late", "late"), calls);
  }

  @Test
  void categoryAndHistogramStorageRoundTripPreservesHitboxStatistics() {
    for (int i = 0; i < 100; i++) {
      reply(context(i, i, null, STANDALONE, 0), i + 40, 2);
    }
    for (int i = 100; i < 200; i++) {
      reply(context(i, i, null, STANDALONE, TRACER_ENTITY_IS_FAR), i + 60, 3);
    }
    for (int i = 200; i < 300; i++) {
      reply(context(i, i, null, STANDALONE, TRACER_ENTITY_IS_NEAR | TRACER_ENTITY_MOVED_FARTHER), i + 150, 5);
    }
    var profile = stream.latency();
    assertEquals(100, profile.entityLatencyDiscrepancy());
    var categories = new FeedbackAnalysisStorage();
    var histogram = new LatencyStorage();
    profile.save(categories, histogram);
    assertArrayEquals(new long[]{4000, 6000, 15000, 0}, categories.accumulatedLatencies());
    assertArrayEquals(new long[]{100, 100, 100, 0}, categories.counts());
    var bytes = ByteStreams.newDataOutput();
    categories.writeTo(bytes);
    histogram.writeTo(bytes);
    var input = ByteStreams.newDataInput(bytes.toByteArray());
    var saved = new FeedbackAnalysisStorage();
    var buckets = new LatencyStorage();
    saved.readFrom(input);
    buckets.readFrom(input);
    var restored = new FeedbackStream(new FeedbackQueue(), () -> false).latency();
    restored.load(saved, buckets);
    assertEquals(40, restored.generalLatency());
    assertEquals(150, restored.entityNearLatency());
    assertEquals(100, restored.entityLatencyDiscrepancy());
    assertEquals(profile.meanLatency(), restored.meanLatency());
    assertEquals(profile.stdDev(), restored.stdDev());
    assertEquals(profile.latencyProbability(330), restored.latencyProbability(330));
  }

  private static List<Long> sequences(FeedbackWindow.Samples samples) {
    return samples.stream().map(result -> result.context().sequence()).toList();
  }

  private static FeedbackSource source(long group, Server type) {
    return new FeedbackSource(group, () -> type, true, null);
  }

  private static FeedbackEvent context(int sequence, int queuedMillis, FeedbackSource source, FeedbackPosition position, int options) {
    return new FeedbackEvent(sequence, sequence, queuedMillis * 1_000_000L, FeedbackTransport.PING, position, source, options);
  }

  private void reply(FeedbackEvent context, double arrivalMillis, long tick) {
    stream.resolved(context, ACKNOWLEDGED, (long) (arrivalMillis * 1_000_000), tick);
  }
}

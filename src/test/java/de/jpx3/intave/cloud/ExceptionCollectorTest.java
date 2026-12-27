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

package de.jpx3.intave.cloud;

import ac.intave.cloud.protocol.packets.ServerboundExceptionReport;
import com.google.common.base.Throwables;
import de.jpx3.intave.cloud.exception.ExceptionCollector;
import de.jpx3.intave.cloud.exception.ExceptionContext;
import de.jpx3.intave.cloud.protocol.CloudTokenFixture;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelOutboundBuffer;
import io.netty.channel.WriteBufferWaterMark;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.nio.channels.ClosedChannelException;
import java.util.ArrayDeque;
import java.util.Set;
import java.util.stream.IntStream;

import static ac.intave.cloud.protocol.Direction.SERVERBOUND;
import static org.junit.jupiter.api.Assertions.*;

final class ExceptionCollectorTest {
  private final ExceptionCollector exceptions = new ExceptionCollector();

  @Test
  void separatesFramelessFailuresByReportingPathWithoutInventingThrowSites() {
    var failure = new ArrayIndexOutOfBoundsException();
    failure.setStackTrace(new StackTraceElement[0]);
    for (int i = 0; i < 2; i++) {
      reportFromHandler(failure);
    }
    exceptions.collect(failure, 3);

    var reports = exceptions.drain();
    assertEquals(2, reports.size());
    var first = reports.get(0);
    assertEquals(2, first.count());
    assertEquals(ArrayIndexOutOfBoundsException.class.getName(), first.exceptionClass());
    assertNull(first.message());
    assertTrue(first.stackTrace().startsWith("[Intave reporter] " + getClass().getName() + ".reportFromHandler:"));
    assertTrue(first.stackTrace().endsWith(Throwables.getStackTraceAsString(failure)));
    assertFalse(first.stackTrace().contains("\tat "));
    assertFalse(reports.get(1).stackTrace().contains(".reportFromHandler:"));
    assertEquals(0, failure.getStackTrace().length);
  }

  private void reportFromHandler(Throwable failure) {
    exceptions.collect(failure, 1);
  }

  @Test
  void preservesExternalStackAndBoundsTheReportingPath() {
    var failure = new ClosedChannelException();
    failure.setStackTrace(new StackTraceElement[]{
      new StackTraceElement("io.netty.channel.AbstractChannel", "write", "AbstractChannel.java", 17)
    });
    reportRecursively(failure, 8);
    var trace = exceptions.drain().get(0).stackTrace();
    assertEquals(3, trace.lines().filter(line -> line.startsWith("[Intave reporter] ")).count());
    assertTrue(trace.endsWith(Throwables.getStackTraceAsString(failure)));
  }

  private void reportRecursively(Throwable failure, int depth) {
    if (depth == 0) {
      reportFromHandler(failure);
    } else {
      reportRecursively(failure, depth - 1);
    }
  }

  @Test
  void keepsExistingIntaveTraceUnchanged() {
    var failure = new IllegalArgumentException("broken");
    exceptions.collect(failure, 1);
    assertEquals(Throwables.getStackTraceAsString(failure), exceptions.drain().get(0).stackTrace());
  }

  @Test
  void cloudWriteContextSurvivesTruncationAndSeparatesChannelStates() {
    var failure = new IllegalStateException("x".repeat(50_000));
    failure.setStackTrace(new StackTraceElement[0]);
    for (boolean active : new boolean[]{true, false, false}) {
      exceptions.collect(failure, 1, ExceptionContext.cloudWrite(active, false));
    }
    var reports = exceptions.drain();
    assertEquals(2, reports.size());
    assertTrue(reports.get(0).stackTrace().startsWith("[Intave cloud write] active=true writable=false\n"));
    var closed = reports.get(1);
    assertEquals(2, closed.count());
    assertEquals(32768, closed.stackTrace().length());
    assertTrue(closed.stackTrace().startsWith("[Intave cloud write] active=false writable=false\n[Intave reporter] "));
    assertTrue(closed.stackTrace().endsWith("..."));
  }

  @Test
  void aggregatesMatchingSnapshotsAndKeepsTheFullTimeRange() {
    var failure = new IllegalStateException("broken", new IllegalArgumentException("cause"));
    var copy = new IllegalStateException("broken", failure.getCause());
    copy.setStackTrace(failure.getStackTrace());
    exceptions.collect(failure, 200);
    exceptions.collect(copy, 100);
    exceptions.collect(failure, 300);
    failure.setStackTrace(new StackTraceElement[0]);
    exceptions.collect(failure, 400);
    exceptions.collect(new IllegalStateException(), 500);

    var reports = exceptions.drain();
    assertEquals(3, reports.size());
    var first = reports.get(0);
    assertEquals(IllegalStateException.class.getName(), first.exceptionClass());
    assertEquals("broken", first.message());
    assertTrue(first.stackTrace().contains("Caused by: java.lang.IllegalArgumentException: cause"));
    assertEquals(3, first.count());
    assertEquals(100, first.firstOccurrence());
    assertEquals(300, first.lastOccurrence());
    assertEquals(1, reports.get(1).count());
    assertNull(reports.get(2).message());
    assertTrue(exceptions.drain().isEmpty());
  }

  @Test
  void retainsCountsForKnownFailuresWhenTheBacklogIsFull() {
    var first = new RuntimeException("first");
    exceptions.collect(first, 1);
    for (int i = 0; i < 150; i++) {
      exceptions.collect(new RuntimeException("other " + i), 2);
    }
    assertFalse(exceptions.collect(new RuntimeException("overflow"), 3));
    assertTrue(exceptions.collect(first, 3));
    var reports = exceptions.drain();
    assertEquals(128, reports.size());
    assertEquals(2, reports.get(0).count());
  }

  @Test
  void brokenExceptionFormattingDoesNotDisruptCollection() {
    exceptions.collect(new RuntimeException() {
      @Override
      public String getMessage() {
        throw new IllegalStateException();
      }
    }, 1);
    assertTrue(exceptions.isEmpty());
    exceptions.collect(new RuntimeException("next"), 2);
    assertEquals("next", exceptions.drain().get(0).message());
  }

  @Test
  void brokenFrameAccessorStillReportsThePrintableFailure() {
    var failure = new RuntimeException("printable") {
      @Override
      public StackTraceElement[] getStackTrace() {
        throw new UnsupportedOperationException();
      }
    };
    assertTrue(exceptions.collect(failure, 1));
    assertEquals(Throwables.getStackTraceAsString(failure), exceptions.drain().get(0).stackTrace());
  }

  @Test
  void capsOversizedMessagesAndTraces() {
    exceptions.collect(new IllegalArgumentException("x".repeat(50_000)), 1);
    var report = exceptions.drain().get(0);
    assertEquals(4096, report.message().length());
    assertEquals(32768, report.stackTrace().length());
    assertTrue(report.stackTrace().endsWith("..."));
  }

  @Test
  void concurrentCollectionAndDrainingAccountForEveryOccurrence() {
    var failure = new RuntimeException("shared");
    int total = IntStream.range(0, 1000).parallel().map(i -> {
      exceptions.collect(failure, i);
      return i % 10 == 0 ? drainCount() : 0;
    }).sum();
    assertEquals(1000, total + drainCount());
  }

  private int drainCount() {
    return exceptions.drain().stream().mapToInt(ServerboundExceptionReport::count).sum();
  }

  @Test
  void stalledChannelLeavesReportsForTheNextWritableSession() throws ReflectiveOperationException {
    var session = new Session(null, new ObjectStore(), Runnable::run);
    var stalled = new EmbeddedChannel() {
      @Override
      protected void doWrite(ChannelOutboundBuffer buffer) {
        // The peer has stopped reading. Flushing cannot drain the transport.
      }
    };
    var replacement = new EmbeddedChannel();
    try {
      setField(session, "channel", stalled);
      session.protocol().overrideAvailablePackets(SERVERBOUND, Set.of("EXCEPTION_REPORT"));
      session.markStarted();
      stalled.config().setWriteBufferWaterMark(new WriteBufferWaterMark(1, 16));
      stalled.write(Unpooled.buffer(32).writeZero(32));
      assertTrue(stalled.isActive());
      assertFalse(stalled.isWritable());

      var failure = new IllegalStateException("queued");
      exceptions.collect(failure, 1);
      exceptions.collect(new RuntimeException("simulation"), 2, ExceptionContext.SIMULATED);
      session.flushExceptions(exceptions, true);
      session.flushExceptions(exceptions);
      assertFalse(exceptions.isEmpty());
      stalled.close();

      exceptions.collect(failure, 3);
      var next = new Session(null, new ObjectStore(), Runnable::run);
      setField(next, "channel", replacement);
      next.protocol().overrideAvailablePackets(SERVERBOUND, Set.of("EXCEPTION_REPORT"));
      next.markStarted();
      next.flushExceptions(exceptions, true);
      assertTrue(assertInstanceOf(ServerboundExceptionReport.class, replacement.readOutbound()).flushImmediately());
      assertNull(replacement.readOutbound());
      next.flushExceptions(exceptions);
      var report = assertInstanceOf(ServerboundExceptionReport.class, replacement.readOutbound());
      assertEquals(2, report.count());
      assertEquals(1, report.firstOccurrence());
      assertEquals(3, report.lastOccurrence());
      assertTrue(exceptions.isEmpty());
    } finally {
      stalled.finishAndReleaseAll();
      replacement.finishAndReleaseAll();
    }
  }

  @Test
  void disconnectBeforeQueuedFlushLeavesReportsForTheNextSession() throws ReflectiveOperationException {
    var queue = new ArrayDeque<Runnable>();
    var session = new Session(null, new ObjectStore(), queue::add);
    var channel = new EmbeddedChannel();
    try {
      setField(session, "channel", channel);
      session.protocol().overrideAvailablePackets(SERVERBOUND, Set.of("EXCEPTION_REPORT"));
      session.markStarted();
      queue.remove().run();
      session.flushExceptions(exceptions);
      assertTrue(queue.isEmpty());

      exceptions.collect(new RuntimeException("background"), 1);
      var simulation = new RuntimeException("simulation");
      exceptions.collect(simulation, 1, ExceptionContext.SIMULATED);
      session.flushExceptions(exceptions, true);
      exceptions.collect(simulation, 2, ExceptionContext.SIMULATED);
      session.flushExceptions(exceptions);
      assertEquals(2, queue.size());
      channel.close();
      queue.forEach(Runnable::run);

      var reports = exceptions.drainImmediate();
      assertEquals(1, reports.size());
      assertEquals(2, reports.get(0).count());
      assertTrue(reports.get(0).flushImmediately());
      assertEquals(1, drainCount());
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void heartbeatAndShutdownSendOnlyPendingReportsAfterNegotiation() throws ReflectiveOperationException {
    var cloud = new Cloud();
    cloud.configInit(new YamlConfiguration());
    assertFalse(cloud.collectException(new RuntimeException("disabled")));
    setField(cloud.config(), "connectionSettings", CloudTokenFixture.token("localhost", 1234));
    setField(cloud.config(), "privacyMode", PrivacyMode.HIGHEST_PRIVACY);
    assertFalse(cloud.collectException(new RuntimeException("private")));
    assertFalse(cloud.collectException(new ClosedChannelException(), ExceptionContext.cloudWrite(false, false)));
    setField(cloud.config(), "privacyMode", PrivacyMode.BEST_DETECTION);
    var failure = new RuntimeException("offline");
    assertTrue(cloud.collectException(failure));
    var session = new Session(null, new ObjectStore(), Runnable::run);
    var channel = new EmbeddedChannel();
    try {
      setField(cloud, "session", session);
      setField(session, "channel", channel);
      session.markStarted();
      var heartbeat = Cloud.class.getDeclaredMethod("heartbeat");
      heartbeat.setAccessible(true);
      heartbeat.invoke(cloud);
      assertNull(channel.readOutbound());

      session.protocol().overrideAvailablePackets(SERVERBOUND, Set.of("EXCEPTION_REPORT"));
      cloud.collectException(failure);
      heartbeat.invoke(cloud);
      var report = assertInstanceOf(ServerboundExceptionReport.class, channel.readOutbound());
      assertEquals("offline", report.message());
      assertEquals(2, report.count());
      assertTrue(report.hasIdempotencyToken());
      heartbeat.invoke(cloud);
      assertNull(channel.readOutbound());

      var closed = new ClosedChannelException();
      closed.setStackTrace(new StackTraceElement[0]);
      assertTrue(cloud.collectException(closed, ExceptionContext.cloudWrite(false, false)));
      heartbeat.invoke(cloud);
      var diagnostic = assertInstanceOf(ServerboundExceptionReport.class, channel.readOutbound());
      assertEquals(ClosedChannelException.class.getName(), diagnostic.exceptionClass());
      assertTrue(diagnostic.stackTrace().startsWith("[Intave cloud write] active=false writable=false\n"
        + "[Intave reporter] " + getClass().getName() + ".heartbeatAndShutdown"));

      cloud.collectException(failure);
      var disable = Cloud.class.getDeclaredMethod("disable");
      disable.setAccessible(true);
      disable.invoke(cloud);
      assertEquals(1, assertInstanceOf(ServerboundExceptionReport.class, channel.readOutbound()).count());
      assertFalse(channel.isActive());
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  private static void setField(Object owner, String name, Object value) throws ReflectiveOperationException {
    var field = owner.getClass().getDeclaredField(name);
    field.setAccessible(true);
    field.set(owner, value);
  }
}

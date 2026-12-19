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

import ac.intave.cloud.protocol.Direction;
import ac.intave.cloud.protocol.ProtocolSpecification;
import ac.intave.cloud.protocol.packets.base.ClientboundDisconnect;
import ac.intave.cloud.protocol.packets.base.ServerboundKeepAlive;
import ac.intave.cloud.protocol.pipeline.Batching;
import ac.intave.cloud.protocol.pipeline.Compression;
import ac.intave.cloud.protocol.pipeline.PacketCodec;
import de.jpx3.intave.cloud.protocol.pipeline.StandardClientRetriever;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.timeout.ReadTimeoutException;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.UnknownHostException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static de.jpx3.intave.cloud.protocol.CloudTokenFixture.SECRET;
import static de.jpx3.intave.cloud.protocol.CloudTokenFixture.token;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;

final class ConnectionDiagnosticsTest {
  private long millis;

  @Test
  void reportsInitializationFailureBeforeDnsOrTcp() {
    var session = new Session(token("localhost", -1));
    var transitions = new LinkedBlockingQueue<Boolean>();
    session.tryToConnect(transitions::add);
    assertFalse(transitions.remove());
    String report = session.connectionReport();
    assertTrue(report.contains("Failed to initialize connection"), report);
    assertTrue(report.contains("localhost:-1, DNS result unavailable"), report);
    assertTrue(report.contains("IllegalArgumentException"), report);
    assertFalse(report.contains("connected for"), report);
  }

  @Test
  void distinguishesFailedDnsFromAnAttemptWithoutAResolutionResult() {
    var diagnostics = new ConnectionDiagnostics(token("cloud.test", 2024), () -> MILLISECONDS.toNanos(millis));
    millis = 230;
    String failure = diagnostics.failed("Unable to connect", new IOException(new UnknownHostException("cloud.test")));
    assertTrue(failure.contains("cloud.test:2024, DNS resolution failed"), failure);
    assertTrue(failure.contains("UnknownHostException"), failure);
    assertTrue(failure.contains("attempt lasted 230 ms"), failure);
    assertFalse(failure.contains("connected for"), failure);
    assertTrue(diagnostics.failed("Connection timed out", null).contains("DNS result unavailable"));
  }

  @Test
  void reportsTheResolvedAddressAndTcpTimingEvenWhenConnectFails() throws Exception {
    var diagnostics = new ConnectionDiagnostics(token("cloud.test", 2024), () -> MILLISECONDS.toNanos(millis));
    var channel = new EmbeddedChannel();
    try {
      channel.pipeline().addLast(diagnostics);
      millis = 20;
      channel.connect(new InetSocketAddress("192.0.2.1", 2024)).sync();
      millis = 55;
      String failure = diagnostics.failed("Unable to connect", new ConnectException("Connection refused"));
      assertTrue(failure.contains("cloud.test:2024, DNS resolved to 192.0.2.1"), failure);
      assertTrue(failure.contains("attempt lasted 55 ms, TCP connect lasted 35 ms"), failure);
      assertTrue(failure.contains("Connection refused"), failure);
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void connectionDurationStartsAtTcpActivationAndSilentClosureDoesNotInventACause() throws Exception {
    var token = token("127.0.0.1", 2024);
    var diagnostics = new ConnectionDiagnostics(token, () -> MILLISECONDS.toNanos(millis));
    var session = new Session(token);
    var channel = new EmbeddedChannel();
    try {
      channel.pipeline().addLast(diagnostics);
      millis = 40;
      channel.connect(new InetSocketAddress("127.0.0.1", 2024)).sync();
      millis = 170;
      channel.pipeline().fireChannelActive();
      millis += 3_600_000;
      assertTrue(channel.writeInbound("data"));
      assertEquals("data", channel.readInbound());
      millis += 120_000;
      String report = diagnostics.closed(session, null, null);
      assertTrue(report.contains("DNS not required"), report);
      assertTrue(report.contains("TCP connect took 130 ms"), report);
      assertTrue(report.contains("connected for 1 h 2 min 0 s, last read 2 min 0 s ago"), report);
      assertTrue(report.contains("without a disconnect message or an exception"), report);
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void silentClosureDistinguishesAQueuedHelloFromACompletedWrite() {
    var token = token("cloud.test", 2024);
    var diagnostics = new ConnectionDiagnostics(token, () -> MILLISECONDS.toNanos(millis));
    var session = new Session(token);
    var channel = new EmbeddedChannel(diagnostics, new Batching(128 * 1024, 500, MILLISECONDS));
    try {
      channel.freezeTime();
      channel.writeOutbound(Unpooled.wrappedBuffer(new byte[]{1, 2, 3}));
      millis = 75;
      channel.advanceTimeBy(millis, MILLISECONDS);
      channel.runScheduledPendingTasks();
      String early = diagnostics.closed(session, null, null);
      assertTrue(early.contains("before Intave finished sending the initial handshake"), early);
      assertFalse(early.contains("rate limit"), early);

      millis = 500;
      channel.advanceTimeBy(425, MILLISECONDS);
      channel.runScheduledPendingTasks();
      String waiting = diagnostics.closed(session, null, null);
      assertTrue(waiting.contains("sent the initial handshake but received no reply"), waiting);
      assertFalse(waiting.contains("before Intave"), waiting);

      session.markStarted();
      String confirmed = diagnostics.closed(session, null, null);
      assertTrue(confirmed.contains("received no encrypted data"), confirmed);
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  @Test
  void longRetryDelaysUseHoursAndMinutes() {
    assertEquals("18.0 seconds", ConnectionDiagnostics.retryDelay(360));
    assertEquals("1 min 15 s", ConnectionDiagnostics.retryDelay(75 * 20));
    assertEquals("24 h", ConnectionDiagnostics.retryDelay(24 * 3600 * 20));
  }

  @Test
  void readsAnEarlyRateLimitReplyBeforeTheHelloFlushes() throws Exception {
    var server = new EmbeddedChannel(new Compression(256), new PacketCodec(new ProtocolSpecification(), Direction.SERVERBOUND));
    try {
      long remaining = 86_400_000L;
      server.writeOutbound(new ClientboundDisconnect("[RATE_LIMITED] Too many malformed handshakes", remaining));
      ByteBuf reply = server.readOutbound();
      Session session = connectLocallyAndClose(s -> s.pipeline().fireChannelRead(reply));
      assertTrue(session.connectionReport().contains("[RATE_LIMITED]"), session::connectionReport);
      assertEquals(remaining, session.reconnectDelayMillis());
      assertFalse(session.connectionReport().contains("No disconnect reason"));
    } finally {
      server.finishAndReleaseAll();
    }
  }

  @Test
  void reportsReadTimeoutFromTheRealPipelineEvenWhenTheCloseFutureSucceeds() throws Exception {
    Session session = connectLocallyAndClose(s ->
      s.pipeline().fireExceptionCaught(new IOException(ReadTimeoutException.INSTANCE))
    );
    String report = session.connectionReport();
    assertTrue(report.contains("during handshake"), report);
    assertTrue(report.contains("DNS resolved to " + InetAddress.getByName("localhost").getHostAddress()), report);
    assertTrue(report.contains("no incoming data"), report);
    assertTrue(report.contains("Read timeout after 120 seconds"), report);
  }

  @Test
  void peerResetFailsQueuedWritesWithoutFlushingToTheBrokenSocket() throws Exception {
    try (var server = new ServerSocket(0, 1, InetAddress.getByName("localhost"))) {
      server.setSoTimeout(5000);
      var session = new Session(token("localhost", server.getLocalPort()));
      var transitions = new LinkedBlockingQueue<Boolean>();
      session.tryToConnect(transitions::add);
      assertEquals(true, transitions.poll(5, SECONDS), session::connectionReport);
      try (var socket = server.accept()) {
        socket.setSoTimeout(5000);
        assertNotEquals(-1, socket.getInputStream().read()); // Wait for the hello batch to leave.
        var writes = new AtomicInteger();
        var pipeline = session.pipeline();
        pipeline.addBefore("batching", "observeWrites", new ChannelOutboundHandlerAdapter() {
          @Override
          public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
            writes.incrementAndGet();
            context.write(message, promise);
          }
        });
        var queued = pipeline.channel().eventLoop()
          .submit(() -> pipeline.write(new ServerboundKeepAlive())).get(5, SECONDS);
        assertFalse(queued.isDone());
        socket.setSoLinger(true, 0);
        socket.close();

        assertEquals(false, transitions.poll(5, SECONDS));
        assertTrue(session.connectionReport().contains("Network pipeline failed"), session::connectionReport);
        assertTrue(queued.await(5, SECONDS));
        assertInstanceOf(IOException.class, queued.cause());
        assertEquals(0, writes.get(), "A reset connection cannot carry a final batch");
      } finally {
        session.close();
      }
    }
  }

  @Test
  void gracefulCloseStillFlushesQueuedWrites() throws Exception {
    connectLocallyAndClose(session -> {
      var queued = session.pipeline().write(new ServerboundKeepAlive());
      session.close();
      assertTrue(queued.awaitUninterruptibly(5, SECONDS));
      assertTrue(queued.isSuccess());
    });
  }

  @Test
  void keepsTheUnderlyingNetworkErrorWhenAnActiveSessionDrops() throws Exception {
    Session session = connectLocallyAndClose(s -> {
      s.markStarted();
      s.pipeline().fireExceptionCaught(new IllegalStateException("Unable to read", new IOException("Connection reset")));
    });
    String report = session.connectionReport();
    assertTrue(report.contains("during active session"), report);
    assertTrue(report.contains("received 0 B, sent 0 B"), report);
    assertTrue(report.contains("IllegalStateException: Unable to read caused by IOException: Connection reset"), report);
    assertFalse(session.started());
  }

  @Test
  void localCloseRetainsTheRequestedDelayUntilReset() throws Exception {
    Session session = connectLocallyAndClose(s -> s.close(1251));
    assertTrue(session.connectionReport().contains("Closed locally by Intave"));
    assertEquals(1251, session.reconnectDelayMillis());
    session.reset();
    assertNull(session.connectionReport());
    assertEquals(0, session.reconnectDelayMillis());
  }

  @Test
  void retainsCloudReasonAndRetryDelayAcrossBothProcessorsWithoutLoggingCredentials() throws Exception {
    var disconnect = new ClientboundDisconnect("maintenance\r\n" + SECRET, 1251);
    for (boolean active : new boolean[]{false, true}) {
      Session session = connectLocallyAndClose(s -> {
        if (active) {
          s.setProcessor(new StandardClientRetriever(s));
          s.markStarted();
        }
        s.pipeline().context("codec").fireChannelRead(disconnect);
      });
      String report = session.connectionReport();
      assertTrue(report.contains(active ? "during active session" : "during handshake"), report);
      assertTrue(report.contains("Cloud requested disconnect (maintenance"), report);
      assertFalse(report.contains(SECRET), report);
      assertFalse(report.contains("\r") || report.contains("\n"), report);
      assertEquals(1251, session.reconnectDelayMillis());
    }
  }

  private static Session connectLocallyAndClose(Consumer<Session> close) throws Exception {
    try (var server = new ServerSocket(0, 1, InetAddress.getByName("localhost"))) {
      server.setSoTimeout(5000);
      var session = new Session(token("localhost", server.getLocalPort()));
      var transitions = new LinkedBlockingQueue<Boolean>();
      session.tryToConnect(transitions::add);
      assertEquals(true, transitions.poll(5, SECONDS), session::connectionReport);
      try (var socket = server.accept()) {
        close.accept(session);
        assertEquals(false, transitions.poll(5, SECONDS));
        return session;
      } finally {
        session.close();
      }
    }
  }
}

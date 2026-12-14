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

import ac.intave.cloud.protocol.packets.base.ClientboundDisconnect;
import de.jpx3.intave.cloud.protocol.pipeline.StandardClientRetriever;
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

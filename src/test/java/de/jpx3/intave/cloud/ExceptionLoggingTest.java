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
import ac.intave.cloud.protocol.packets.base.ServerboundKeepAlive;
import ac.intave.cloud.protocol.pipeline.Batching;
import ac.intave.cloud.protocol.pipeline.PacketCodec;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.cloud.exception.ExceptionCollector;
import de.jpx3.intave.cloud.protocol.CloudTokenFixture;
import de.jpx3.intave.security.HashAccess;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelOutboundBuffer;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sun.reflect.ReflectionFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static ac.intave.cloud.protocol.Direction.CLIENTBOUND;
import static org.junit.jupiter.api.Assertions.*;

final class ExceptionLoggingTest {
  @Test
  void reportsStandaloneAndTransportFailuresWithoutReportingFailedReports(@TempDir Path temp) throws Exception {
    var cloud = new Cloud();
    cloud.configInit(new YamlConfiguration());
    field(CloudConfig.class, "connectionSettings").set(cloud.config(), CloudTokenFixture.token("localhost", 1234));
    var collector = (ExceptionCollector) field(Cloud.class, "exceptions").get(cloud);
    var console = Logger.getAnonymousLogger();
    console.setUseParentHandlers(false);
    var server = Proxy.newProxyInstance(Server.class.getClassLoader(), new Class[]{Server.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "getLogger" -> console;
        case "getUpdateFolderFile" -> temp.resolve("update").toFile();
        default -> throw new AssertionError(method);
      });
    var plugin = allocate(IntavePlugin.class);
    field(JavaPlugin.class, "server").set(plugin, server);
    field(IntavePlugin.class, "cloud").set(plugin, cloud);
    var logger = allocate(IntaveLogger.class);
    field(IntaveLogger.class, "plugin").set(logger, plugin);
    field(IntaveLogger.class, "outputStreams").set(logger, List.of());

    var channel = new EmbeddedChannel(new ChannelOutboundHandlerAdapter() {
      @Override
      public void write(ChannelHandlerContext context, Object packet, ChannelPromise promise) {
        var failure = new IOException("write failed for " + packet.getClass().getSimpleName());
        failure.setStackTrace(new StackTraceElement[0]);
        promise.setFailure(failure);
      }
    });
    var session = new Session(null, new ObjectStore(), Runnable::run);
    field(Session.class, "channel").set(session, channel);
    session.markStarted();
    var singleton = field(IntaveLogger.class, "singletonInstance");
    var bukkit = field(Bukkit.class, "server");
    var oldLogger = singleton.get(null);
    var oldServer = bukkit.get(null);
    var oldColor = IntaveLogger.DISABLE_COLOR_OUTPUT;
    var oldError = System.err;
    var output = new ByteArrayOutputStream();
    try {
      bukkit.set(null, server);
      singleton.set(null, logger);
      IntaveLogger.DISABLE_COLOR_OUTPUT = true;
      System.setErr(new PrintStream(output));
      var stream = new InputStream() {
        @Override public int read() throws IOException {
          throw new IOException("broken stream");
        }
      };
      assertEquals("~invalid", HashAccess.readHashFromStream(stream));
      session.sendPacket(new ServerboundKeepAlive());
      session.sendPacket(new ServerboundExceptionReport(new Exception(), 1));
      var missingStack = new ArrayIndexOutOfBoundsException("missing stack");
      missingStack.setStackTrace(new StackTraceElement[0]);
      IntaveLogger.report("local-only connection details", missingStack);

      var reports = collector.drain();
      assertEquals(List.of("broken stream", "write failed for ServerboundKeepAlive", "missing stack"),
        reports.stream().map(ServerboundExceptionReport::message).toList());
      assertTrue(reports.stream().allMatch(report -> report.count() == 1));
      assertTrue(reports.get(1).stackTrace().startsWith("[Intave cloud write] active=true writable=true\n"
        + "[Intave reporter] " + Session.class.getName() + "."));
      assertTrue(reports.get(2).stackTrace().startsWith("[Intave reporter] " + getClass().getName() + "."));
      assertFalse(reports.get(2).stackTrace().contains("local-only connection details"));
      assertTrue(output.toString().contains("java.io.IOException: broken stream"));
      assertTrue(output.toString().contains("write failed for ServerboundExceptionReport"));

      var local = new ByteArrayOutputStream();
      field(IntaveLogger.class, "outputStreams").set(logger, List.of(new PrintStream(local)));
      checkBatchFailure(session, collector, local);
    } finally {
      System.setErr(oldError);
      IntaveLogger.DISABLE_COLOR_OUTPUT = oldColor;
      singleton.set(null, oldLogger);
      bukkit.set(null, oldServer);
      channel.finishAndReleaseAll();
    }
  }

  private static void checkBatchFailure(Session session, ExceptionCollector collector, ByteArrayOutputStream local)
    throws ReflectiveOperationException {
    var batching = new Batching(128 * 1024, 500, TimeUnit.MILLISECONDS);
    var channel = new EmbeddedChannel(batching, new PacketCodec(session.protocol(), CLIENTBOUND)) {
      @Override
      protected void doWrite(ChannelOutboundBuffer buffer) {
        // Hold the first batch in Netty while the next one is still being assembled.
      }
    };
    try {
      channel.freezeTime();
      field(Session.class, "channel").set(session, channel);
      for (int i = 0; i < 32; i++) {
        session.sendPacket(new ServerboundKeepAlive());
      }
      channel.advanceTimeBy(1, TimeUnit.SECONDS);
      channel.runScheduledPendingTasks();
      session.sendPacket(new ServerboundKeepAlive());
      session.sendPacket(new ServerboundKeepAlive());
      session.sendPacket(new ServerboundExceptionReport(new Exception(), 1));
      assertNull(channel.readOutbound());
      // An abrupt disconnect bypasses Batching.close and fails every pending promise.
      channel.pipeline().context(batching).close();
      channel.runPendingTasks();
      var reports = collector.drain();
      assertEquals(List.of(2, 32), reports.stream().map(ServerboundExceptionReport::count).sorted().toList());
      assertTrue(reports.stream().allMatch(report ->
        report.stackTrace().startsWith("[Intave cloud write] active=false writable=false")));
      String log = local.toString();
      assertEquals(2, log.lines().filter(line -> line.contains("ClosedChannelException")).count());
      assertTrue(log.contains("KEEP_ALIVE v1=32"));
      assertTrue(log.contains("KEEP_ALIVE v1=2, EXCEPTION_REPORT v1=1"));
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
    Field field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }

  private static <T> T allocate(Class<T> type) throws ReflectiveOperationException {
    return type.cast(ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(type, Object.class.getConstructor()).newInstance());
  }
}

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

package de.jpx3.intave.module.tracker.player;

import ac.intave.cloud.protocol.packets.player.ClientboundSetPacketLoggingState;
import ac.intave.cloud.protocol.packets.player.ServerboundPacketLog;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerLogout;
import de.jpx3.intave.cloud.ObjectStore;
import de.jpx3.intave.cloud.Session;
import de.jpx3.intave.cloud.protocol.pipeline.StandardClientRetriever;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.event.PacketSubscription;
import de.jpx3.intave.packet.wire.connection.PingWirePacket;
import de.jpx3.intave.packet.wire.connection.PongWirePacket;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerQuitEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;

import static ac.intave.cloud.protocol.packets.player.ClientboundSetPacketLoggingState.PacketLoggingState.START;
import static ac.intave.cloud.protocol.packets.player.ClientboundSetPacketLoggingState.PacketLoggingState.STOP;
import static org.junit.jupiter.api.Assertions.*;

class PacketLoggingTest {
  @TempDir Path directory;

  @Test
  void cloudSessionLogsBothDirectionsAndCanBeCollectedAfterQuit() {
    PacketLogging logging = new PacketLogging() {
      @Override Path packetLogDirectory() { return directory; }
    };
    UUID id = UUID.randomUUID();
    Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
      (proxy, method, args) -> method.getName().equals("getUniqueId") ? id : "TestPlayer");
    User target = user(id);
    PacketSubscription cancel = PacketSubscription.mutable((event, cancellation) -> cancellation.setCancelled(true));
    PacketEventBus.addListener(cancel, PacketType.Server.PING);
    try {
      logging.setPacketLoggingState(player, true);
      logging.setPacketLoggingState(player, true);
      PacketEventBus.dispatch(new PacketReceiveEvent(target, new PongWirePacket(17)));
      PingWirePacket ping = new PingWirePacket(23);
      PacketEventBus.dispatch(new PacketSendEvent(target, ping));
      assertFalse(ping.couldHaveBeenMutated());
      PacketEventBus.dispatch(new PacketSendEvent(user(UUID.randomUUID()), ping));
      logging.logSystemMessage(target, () -> "system message");
      logging.onQuit(new PlayerQuitEvent(player, ""));
      logging.logSystemMessage(target, () -> fail("Closed stream should not format system messages"));
      List<String> lines = logging.setPacketLoggingState(id, null, false);
      assertEquals(3, lines.size());
      assertTrue(lines.get(0).endsWith(" --in--> PONG {id=17}"), lines::toString);
      assertTrue(lines.get(1).endsWith(" <--out-- PING (cancelled) {id=23}"), lines::toString);
      assertTrue(lines.get(2).endsWith(" system message"));
      assertTrue(logging.setPacketLoggingState(id, null, false).isEmpty());
    } finally {
      logging.disable();
      PacketEventBus.removeListener(cancel);
    }
  }

  private static User user(UUID id) {
    return (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> method.getName().equals("hasPlayer") ? true : id);
  }

  @Nested
  class CloudRequests {
    final UUID id = UUID.randomUUID();
    final Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "getUniqueId" -> id;
        case "getEntityId" -> 1024;
        case "getName" -> "TestPlayer";
        case "isOnline" -> true;
        default -> throw new AssertionError(method);
      });
    final User user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "id" -> id;
        case "hasPlayer" -> true;
        case "player" -> player;
        case "unregister" -> null;
        default -> throw new AssertionError(method);
      });
    final PacketLogging logging = new PacketLogging() {
      @Override Path packetLogDirectory() { return directory; }
    };
    final Session session = new Session(null, new ObjectStore(), Runnable::run);
    final EmbeddedChannel cloud = new EmbeddedChannel(new StandardClientRetriever(session));
    Map<Class<? extends Module>, Module> modules;
    Field executor;
    Object previousExecutor;
    Module previousLogging;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void connect() throws ReflectiveOperationException {
      field(Session.class, "channel").set(session, cloud);
      field(Session.class, "started").setBoolean(session, true);
      Object pool = field(Modules.class, "pool").get(null);
      modules = (Map<Class<? extends Module>, Module>) field(pool.getClass(), "moduleClassMappings").get(pool);
      executor = field(Synchronizer.class, "synchronizationExecutor");
      previousExecutor = executor.get(null);
      previousLogging = modules.put(PacketLogging.class, logging);
      executor.set(null, (Executor) Runnable::run);
      UserRepository.manuallyRegisterUser(player, user);
      session.setUserId(id, 42L);
    }

    void logout() {
      logging.onQuit(new PlayerQuitEvent(player, ""));
      session.sendUserLogout(user);
      UserRepository.unregisterUser(player);
      assertInstanceOf(ServerboundPlayerLogout.class, cloud.readOutbound());
    }

    @Test
    void oversizedEntryDoesNotPreventTheRestOfTheUpload() {
      cloud.writeInbound(new ClientboundSetPacketLoggingState(42L, START));
      logging.logSystemMessage(user, () -> "x".repeat(65_536));
      logging.logSystemMessage(user, () -> "still recording");
      cloud.writeInbound(new ClientboundSetPacketLoggingState(42L, STOP));
      ServerboundPacketLog log = assertInstanceOf(ServerboundPacketLog.class, cloud.readOutbound());
      assertEquals(2, log.packetLog().size());
      assertTrue(log.packetLog().get(0).contains("UTF limit"));
      assertTrue(log.packetLog().get(1).endsWith(" still recording"));
    }

    @Test
    void rotatingRemoteLogsLeaveNoFilesAndDoNotInterruptLocalLogging() throws Exception {
      cloud.writeInbound(new ClientboundSetPacketLoggingState(42L, START));
      logging.logSystemMessage(user, () -> "first → segment");
      cloud.writeInbound(new ClientboundSetPacketLoggingState(42L, STOP));
      ServerboundPacketLog first = assertInstanceOf(ServerboundPacketLog.class, cloud.readOutbound());
      assertTrue(first.packetLog().get(0).endsWith(" first → segment"));
      try (var files = Files.list(directory)) {
        assertEquals(0, files.count());
      }

      logging.setPacketLoggingState(player, true);
      cloud.writeInbound(new ClientboundSetPacketLoggingState(42L, START));
      logging.logSystemMessage(user, () -> "both");
      cloud.writeInbound(new ClientboundSetPacketLoggingState(42L, STOP));
      logging.logSystemMessage(user, () -> "local only");
      ServerboundPacketLog second = assertInstanceOf(ServerboundPacketLog.class, cloud.readOutbound());
      assertEquals(1, second.packetLog().size());
      assertTrue(second.packetLog().get(0).endsWith(" both"));
      List<String> local = logging.setPacketLoggingState(player, false);
      assertEquals(2, local.size());
      assertTrue(local.get(1).endsWith(" local only"));
    }

    @Test
    void stopAfterRejoinUploadsOnlyTheOriginalRecording() {
      cloud.writeInbound(new ClientboundSetPacketLoggingState(42L, START));
      cloud.writeInbound(new ClientboundSetPacketLoggingState(42L, START));
      PacketEventBus.dispatch(new PacketReceiveEvent(user, new PongWirePacket(17)));
      logout();
      assertNull(session.playerUUIDBy(42L));

      UserRepository.manuallyRegisterUser(player, user);
      session.setUserId(id, 43L);
      cloud.writeInbound(new ClientboundSetPacketLoggingState(43L, START));
      cloud.writeInbound(new ClientboundSetPacketLoggingState(42L, STOP));
      ServerboundPacketLog first = assertInstanceOf(ServerboundPacketLog.class, cloud.readOutbound());
      assertEquals(42L, first.playerId());
      assertEquals(1, first.packetLog().size());
      assertTrue(first.packetLog().get(0).endsWith(" --in--> PONG {id=17}"));

      cloud.writeInbound(new ClientboundSetPacketLoggingState(42L, STOP));
      assertNull(cloud.readOutbound());
      PacketEventBus.dispatch(new PacketReceiveEvent(user, new PongWirePacket(23)));
      logout();
      cloud.writeInbound(new ClientboundSetPacketLoggingState(43L, STOP));
      ServerboundPacketLog second = assertInstanceOf(ServerboundPacketLog.class, cloud.readOutbound());
      assertEquals(43L, second.playerId());
      assertEquals(1, second.packetLog().size());
      assertTrue(second.packetLog().get(0).endsWith(" --in--> PONG {id=23}"));
    }

    @Test
    void reassigningACloudIdDoesNotExposeThePreviousPlayersLog() {
      cloud.writeInbound(new ClientboundSetPacketLoggingState(42L, START));
      PacketEventBus.dispatch(new PacketReceiveEvent(user, new PongWirePacket(17)));
      logout();
      session.setUserId(UUID.randomUUID(), 42L);
      cloud.writeInbound(new ClientboundSetPacketLoggingState(42L, STOP));
      ServerboundPacketLog log = assertInstanceOf(ServerboundPacketLog.class, cloud.readOutbound());
      assertEquals(42L, log.playerId());
      assertTrue(log.packetLog().isEmpty());
    }

    @AfterEach
    void disconnect() throws IllegalAccessException {
      UserRepository.unregisterUser(player);
      executor.set(null, previousExecutor);
      if (previousLogging == null) modules.remove(PacketLogging.class);
      else modules.put(PacketLogging.class, previousLogging);
      session.reset();
      cloud.finishAndReleaseAll();
      logging.disable();
    }
  }

  private static Field field(Class<?> owner, String name) throws NoSuchFieldException {
    Field field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }
}

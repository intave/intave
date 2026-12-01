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

package de.jpx3.intave.module.tracker.player;

import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.event.PacketSubscription;
import de.jpx3.intave.packet.wire.connection.PingWirePacket;
import de.jpx3.intave.packet.wire.connection.PongWirePacket;
import de.jpx3.intave.user.User;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerQuitEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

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
      PacketEventBus.dispatch(new PacketReceiveEvent(target, PacketType.Client.PONG, new PongWirePacket(17)));
      PingWirePacket ping = new PingWirePacket(23);
      PacketEventBus.dispatch(new PacketSendEvent(target, PacketType.Server.PING, ping));
      assertFalse(ping.couldHaveBeenMutated());
      PacketEventBus.dispatch(new PacketSendEvent(user(UUID.randomUUID()), PacketType.Server.PING, ping));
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
}

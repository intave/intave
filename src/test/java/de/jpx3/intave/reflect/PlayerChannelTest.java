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

package de.jpx3.intave.reflect;

import io.netty.channel.Channel;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class PlayerChannelTest {
  @Test
  void resolvesBothDirectionsUsingOnlyTheActivePlayListener() {
    PlayerChannel.Access access = new PlayerChannel.Access(CraftPlayer.class);
    EmbeddedChannel channel = new EmbeddedChannel();
    try {
      ServerPlayer handle = new ServerPlayer();
      handle.bukkit = (Player) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{CraftPlayer.class},
        (proxy, method, args) -> handle);
      assertNull(access.findChannel(handle.bukkit));
      assertNull(access.playerOf(channel));

      Connection manager = new Connection();
      manager.channel = channel;
      channel.pipeline().addLast("renamed-connection", manager);
      handle.listener = new ServerGamePacketListenerImpl(manager, handle);
      manager.disconnectListener = handle.listener;
      manager.active = new PacketListener() {};
      assertNull(access.playerOf(channel));

      manager.active = handle.listener;
      assertSame(handle.bukkit, access.playerOf(channel));
      assertSame(channel, access.findChannel(handle.bukkit));
      manager.active = null;
      assertNull(access.playerOf(channel));
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  interface CraftPlayer extends Player {
    ServerPlayer getHandle();
  }

  static class ServerPlayer {
    private Player bukkit;
    private ServerGamePacketListenerImpl listener;
    public Player getBukkitEntity() { return bukkit; }
  }

  interface PacketListener {}

  static class Connection extends ChannelInboundHandlerAdapter {
    private Channel channel;
    private PacketListener disconnectListener;
    private PacketListener active;
    public PacketListener k() { return active; }
  }

  static class CommonListener implements PacketListener {
    private final Connection connection;
    private final ServerPlayer originalPlayer = new ServerPlayer();
    CommonListener(Connection connection) { this.connection = connection; }
  }

  static class ServerGamePacketListenerImpl extends CommonListener {
    private final ServerPlayer player;
    ServerGamePacketListenerImpl(Connection connection, ServerPlayer player) {
      super(connection);
      this.player = player;
    }
  }
}

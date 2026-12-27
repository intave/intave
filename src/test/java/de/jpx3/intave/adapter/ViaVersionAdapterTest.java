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

package de.jpx3.intave.adapter;

import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.connection.HandshakeWirePacket;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ViaVersionAdapterTest {
  @Test
  void usesTheHandshakeAndFallsBackToTheServerWhenItIsUnavailable() throws Exception {
    Field currentVersion = MinecraftVersion.class.getDeclaredField("currentVersion");
    currentVersion.setAccessible(true);
    Object previousVersion = currentVersion.get(null);
    EmbeddedChannel channel = new EmbeddedChannel();
    try {
      currentVersion.set(null, MinecraftVersions.VER26_3);
      assertEquals(777, ViaVersionAdapter.nativeProtocolVersion(null));
      assertEquals(777, ViaVersionAdapter.nativeProtocolVersion(channel));
      channel.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
      channel.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
      try (Binding binding = Binding.bind(channel)) {
        assertEquals(777, ViaVersionAdapter.nativeProtocolVersion(channel));
        ByteBuf handshake = Unpooled.buffer();
        WirePackets.encodePacket(ConnectionState.HANDSHAKING, new HandshakeWirePacket(47, "localhost", 25565, ConnectionState.LOGIN), 47, handshake);
        assertTrue(channel.writeInbound(handshake));
        channel.<ByteBuf>readInbound().release();
        assertEquals(ConnectionState.LOGIN, binding.connectionState());
        assertEquals(47, ViaVersionAdapter.nativeProtocolVersion(channel));
      }
    } finally {
      channel.finishAndReleaseAll();
      currentVersion.set(null, previousVersion);
    }
  }
}

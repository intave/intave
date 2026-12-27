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

package de.jpx3.intave.player.inventory;

import de.jpx3.intave.block.cache.BlockCaches;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.packet.PacketDirection;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.immutable.WindowCloseInPacket;
import de.jpx3.intave.packet.contract.immutable.WindowCloseOutPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.Location;

import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static org.junit.jupiter.api.Assertions.*;

public final class InventoryTestConnection implements AutoCloseable {
  private final EmbeddedChannel channel = new EmbeddedChannel();
  private final Binding binding;
  public final User user;

  public InventoryTestConnection(int protocol) throws ReflectiveOperationException {
    channel.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
    channel.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
    binding = Binding.bind(channel);
    setBindingField("connectionState", PLAY);
    setBindingField("protocolVersion", protocol);
    user = createUser(protocol, binding);
    setBindingField("user", user);
  }

  private void setBindingField(String name, Object value) throws ReflectiveOperationException {
    var field = Binding.class.getDeclaredField(name);
    field.setAccessible(true);
    field.set(binding, value);
  }

  public static User user(int protocol) {
    return createUser(protocol, null);
  }

  private static User createUser(int protocol, Binding binding) {
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    });
    var cache = BlockCaches.emptyCache();
    return UserFactory.createTestUserFor(player, (user, method) -> switch (method) {
      case "protocolVersion" -> protocol;
      case "blockCache" -> cache;
      case "binding" -> binding;
      default -> null;
    });
  }

  public void assertClose(int containerId) {
    assertEquals(containerId, assertInstanceOf(WindowCloseInPacket.class, read(SERVERBOUND)).containerId());
    assertEquals(containerId, assertInstanceOf(WindowCloseOutPacket.class, read(CLIENTBOUND)).containerId());
  }

  public void acknowledgeClose() {
    PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, read(CLIENTBOUND)));
  }

  private Packet read(PacketDirection direction) {
    ByteBuf bytes = direction == SERVERBOUND ? channel.readInbound() : channel.readOutbound();
    assertNotNull(bytes, direction.name());
    try {
      return WirePackets.decodePacket(direction, PLAY, binding.protocolVersion(), bytes);
    } finally {
      bytes.release();
    }
  }

  public void assertNoPackets() {
    assertTrue(channel.inboundMessages().isEmpty());
    assertTrue(channel.outboundMessages().isEmpty());
  }

  @Override
  public void close() {
    binding.close();
    channel.finishAndReleaseAll();
  }
}

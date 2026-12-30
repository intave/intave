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

package de.jpx3.intave.module.feedback;

import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.block.cache.MockFullBlockStaticPlane;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.mutable.MutableEntityMetadataPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.PositionMoveRotation;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.Location;
import org.bukkit.event.player.PlayerJoinEvent;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.CLIENT_TICK_END;
import static org.junit.jupiter.api.Assertions.*;

public final class FeedbackTestClient implements AutoCloseable {
  public final EmbeddedChannel channel = new EmbeddedChannel();
  public final Binding binding;
  public final User user;
  public final int protocol;
  public final List<Position> teleports = new ArrayList<>();
  public final List<String> messages = new ArrayList<>();
  public boolean debugFeedback;

  public FeedbackTestClient(int protocol) throws Exception {
    this.protocol = protocol;
    channel.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
    channel.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
    binding = Binding.bind(channel);
    var world = FakeWorldFactory.createWorld((method, args) -> method.equals("isChunkLoaded") ? true : null);
    UUID id = UUID.randomUUID();
    var player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "getUniqueId" -> id;
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    });
    var blocks = new MockFullBlockStaticPlane();
    User delegate = UserFactory.createTestUserFor(player, (ignored, method) -> switch (method) {
      case "binding" -> binding;
      case "blockCache" -> blocks;
      case "protocolVersion" -> protocol;
      case "trustFactor" -> TrustFactor.YELLOW;
      case "justJoined" -> false;
      default -> null;
    });
    user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class}, (proxy, method, args) -> {
      if (method.getName().equals("receives") && args[0] == MessageChannel.DEBUG_FEEDBACK) {
        return debugFeedback;
      }
      if (method.getName().equals("sendMessage")) {
        messages.add((String) args[0]);
        return null;
      }
      if (method.getName().equals("teleport") && args != null && args.length > 0) {
        if (args[0] instanceof Position position) {
          teleports.add(position);
          return null;
        }
        if (args[0] instanceof PositionMoveRotation change) {
          teleports.add(change.position());
          if (args.length == 3 && args[2] instanceof Runnable onSent) {
            onSent.run();
          }
          return null;
        }
      }
      return method.invoke(delegate, args);
    });
    setBindingField("user", user);
    setBindingField("protocolVersion", protocol);
    setBindingField("connectionState", PLAY);
    int delimiter = PacketTypeRegistries.clientbound().idOf(PLAY, PacketType.Server.BUNDLE_DELIMITER, protocol);
    if (delimiter >= 0) {
      setBindingField("bundleDelimiterId", delimiter);
      setBindingField("bundleDelimiter", WirePackets.createPlayPacket(PacketType.Server.BUNDLE_DELIMITER, protocol));
    }
  }

  public PlayerJoinEvent bukkitJoin() {
    var player = user.player();
    UserRepository.manuallyRegisterUser(player, user);
    return new PlayerJoinEvent(player, "");
  }

  public PacketReceiveEvent sendHealthMetadata(float health) {
    MutableEntityMetadataPacket packet = WirePackets.createPlayPacket(PacketType.Server.ENTITY_METADATA, protocol);
    packet.setEntityId(user.entityId());
    packet.setHealth(health);
    var sent = PacketEventBus.dispatch(new PacketSendEvent(user, packet));
    return NativeFeedbackTestSupport.acknowledgement(user, sent.get(1));
  }

  public void receiveClientTickEnd() {
    Packet packet = WirePackets.createPlayPacket(CLIENT_TICK_END, protocol);
    assertTrue(receive(new PacketReceiveEvent(user, packet)));
  }

  public void acknowledge(ConnectionState state, PacketType.Client type) {
    int id = PacketTypeRegistries.serverbound().idOf(state, type, protocol);
    assertTrue(id >= 0);
    ByteBuf packet = channel.alloc().buffer();
    VARINT.encode(packet, id);
    assertTrue(channel.writeInbound(packet));
    channel.<ByteBuf>readInbound().release();
  }

  public PacketReceiveEvent readFeedback() {
    channel.runPendingTasks();
    ByteBuf bytes = channel.readOutbound();
    assertNotNull(bytes);
    try {
      Packet packet = WirePackets.decodePacket(CLIENTBOUND, PLAY, protocol, bytes);
      NativeFeedbackTestSupport.assertFeedbackType(protocol, packet.type(), false);
      return NativeFeedbackTestSupport.acknowledgement(user, packet);
    } finally {
      bytes.release();
    }
  }

  public boolean receive(PacketReceiveEvent reply) {
    ByteBuf bytes = channel.alloc().buffer();
    WirePackets.encodePacket(PLAY, reply.packet(), protocol, bytes);
    boolean forwarded = channel.writeInbound(bytes);
    if (forwarded) {
      channel.<ByteBuf>readInbound().release();
    }
    return forwarded;
  }

  @Override
  public void close() {
    UserRepository.unregisterUser(user.player());
    binding.close();
    channel.finishAndReleaseAll();
  }

  private void setBindingField(String name, Object value) throws ReflectiveOperationException {
    var field = Binding.class.getDeclaredField(name);
    field.setAccessible(true);
    field.set(binding, value);
  }
}

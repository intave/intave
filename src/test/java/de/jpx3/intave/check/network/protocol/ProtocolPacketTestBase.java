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

package de.jpx3.intave.check.network.protocol;

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.cache.BlockCaches;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.CheckConfiguration;
import de.jpx3.intave.check.network.Protocol;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.module.test.PhysicsTestRecorder;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.module.violation.ViolationProcessor;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.mutable.MutableTeleportAcceptPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static de.jpx3.intave.adapter.MinecraftVersions.VER26_3;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static org.junit.jupiter.api.Assertions.*;

abstract class ProtocolPacketTestBase {
  final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
  private final EmbeddedChannel channel = new EmbeddedChannel();
  private long incomingPacketNumber;
  Protocol check;
  Binding binding;
  private MinecraftVersion savedVersion;
  private Server savedServer;
  private Map<Class<?>, Object> modules;
  private Object savedProcessor;
  private Object savedRecorder;
  private Object savedLogging;
  final List<String> diagnostics = new ArrayList<>();
  int reports;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() throws Exception {
    savedVersion = (MinecraftVersion) field(MinecraftVersion.class, "currentVersion").get(null);
    MinecraftVersion.setCurrent(VER26_3);
    check = (Protocol) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(Protocol.class, Object.class.getConstructor()).newInstance();
    field(Check.class, "enabled").set(check, true);
    var config = new CheckConfiguration(check);
    config.setSettings(Map.of());
    field(Check.class, "checkConfiguration").set(check, config);
    channel.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
    channel.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
    binding = Binding.bind(channel);
    field(Binding.class, "connectionState").set(binding, PLAY);

    // Use the normal offline-player exit in ViolationProcessor. Each submitted report looks up its player once.
    var pool = field(Modules.class, "pool").get(null);
    modules = (Map<Class<?>, Object>) field(pool.getClass(), "moduleClassMappings").get(pool);
    savedRecorder = modules.put(PhysicsTestRecorder.class, new PhysicsTestRecorder());
    savedProcessor = modules.put(ViolationProcessor.class, new ViolationProcessor());
    savedLogging = modules.put(PacketLogging.class, new PacketLogging() {
      @Override
      public void logSystemMessage(User target, Supplier<String> message) {
        diagnostics.add(message.get());
      }
    });
    savedServer = Bukkit.getServer();
    field(Bukkit.class, "server").set(null, Proxy.newProxyInstance(Server.class.getClassLoader(), new Class<?>[]{Server.class},
      (proxy, method, args) -> {
        if (method.getName().equals("getPlayer")) reports++;
        return null;
      }));
  }

  @AfterEach
  void tearDown() throws Exception {
    linker.disable();
    binding.close();
    channel.finishAndReleaseAll();
    field(Bukkit.class, "server").set(null, savedServer);
    if (savedRecorder == null) modules.remove(PhysicsTestRecorder.class);
    else modules.put(PhysicsTestRecorder.class, savedRecorder);
    if (savedProcessor == null) modules.remove(ViolationProcessor.class);
    else modules.put(ViolationProcessor.class, savedProcessor);
    if (savedLogging == null) modules.remove(PacketLogging.class);
    else modules.put(PacketLogging.class, savedLogging);
    field(MinecraftVersion.class, "currentVersion").set(null, savedVersion);
  }

  PacketReceiveEvent acknowledge(User user, int id) {
    MutableTeleportAcceptPacket accept = packet(user, TELEPORT_ACCEPT);
    accept.setTeleportId(id);
    return receive(user, TELEPORT_ACCEPT, accept);
  }

  User user(int protocol) {
    return user(protocol, BlockCaches.emptyCache());
  }

  User user(int protocol, BlockCache cache) {
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "isDead", "isOnGround" -> false;
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      case "getMainHand" -> throw new AssertionError("Settings must come from the client packet");
      default -> null;
    });
    return UserFactory.createTestUserFor(player, (ignored, method) -> switch (method) {
      case "protocolVersion" -> protocol;
      case "blockCache" -> cache;
      case "binding" -> binding;
      default -> null;
    });
  }

  static <T extends Packet> T packet(User user, Client type) {
    return WirePackets.createPlayPacket(type, user.protocolVersion());
  }

  PacketReceiveEvent receive(User user, Client type) {
    return receive(user, type, packet(user, type));
  }

  PacketReceiveEvent receive(User user, Client type, Packet packet) {
    assertSame(type, packet.type());
    var bytes = Unpooled.buffer();
    try {
      var state = user.binding().connectionState();
      WirePackets.encodePacket(state, packet, user.protocolVersion(), bytes);
      var decoded = WirePackets.decodeServerboundPacket(state, user.protocolVersion(), bytes);
      var event = new PacketReceiveEvent(user, decoded, false, ++incomingPacketNumber);
      PacketEventBus.dispatch(event);
      return event;
    } finally {
      bytes.release();
    }
  }

  static Field field(Class<?> owner, String name) throws NoSuchFieldException {
    var field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }
}

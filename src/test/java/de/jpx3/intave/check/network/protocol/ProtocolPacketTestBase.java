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

import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.cache.BlockCaches;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.CheckConfiguration;
import de.jpx3.intave.check.network.Protocol;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.CorrectionProcessor;
import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.linker.OneForAll;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.module.test.PhysicsTestRecorder;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.module.trustfactor.TrustFactorService;
import de.jpx3.intave.module.violation.ViolationProcessor;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.immutable.PlayerActionPacket;
import de.jpx3.intave.packet.contract.mutable.MutableClientCommandPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerActionPacket;
import de.jpx3.intave.packet.contract.mutable.MutableRespawnPacket;
import de.jpx3.intave.packet.contract.mutable.MutableTeleportAcceptPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.ClientCommand;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.PlayerAction;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.test.MockEmptyInventory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.version.MinecraftVersion;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.metadata.MetadataValue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.contract.PacketType.Server.RESPAWN;
import static de.jpx3.intave.version.MinecraftVersions.VER26_3;
import static org.junit.jupiter.api.Assertions.*;

abstract class ProtocolPacketTestBase {
  private static final StackWalker CALLERS = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
  private static final World EMPTY_WORLD = FakeWorldFactory.createWorld((name, args) -> name.equals("isChunkLoaded") ? true : null);
  final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
  final EmbeddedChannel channel = new EmbeddedChannel();
  private long incomingPacketNumber;
  Protocol check;
  Binding binding;
  private MinecraftVersion savedVersion;
  private Server savedServer;
  private World world;
  private Map<Class<?>, Object> modules;
  private Object savedProcessor;
  private Object savedCorrections;
  private Object savedRecorder;
  private Object savedLogging;
  private Object savedTrustFactors;
  final List<String> diagnostics = new ArrayList<>();
  int reports;
  int foodLevel = 20;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() throws Exception {
    savedVersion = (MinecraftVersion) field(MinecraftVersion.class, "currentVersion").get(null);
    savedServer = Bukkit.getServer();
    MinecraftVersion.setCurrent(VER26_3);
    check = enabledCheck(Protocol.class);
    channel.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
    channel.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
    binding = Binding.bind(channel);
    field(Binding.class, "connectionState").set(binding, PLAY);

    // Use the normal offline-player exit in ViolationProcessor. Each submitted report looks up its player once.
    var pool = field(Modules.class, "pool").get(null);
    modules = (Map<Class<?>, Object>) field(pool.getClass(), "moduleClassMappings").get(pool);
    savedTrustFactors = modules.get(TrustFactorService.class);
    savedRecorder = modules.put(PhysicsTestRecorder.class, new PhysicsTestRecorder());
    savedProcessor = modules.put(ViolationProcessor.class, new ViolationProcessor());
    savedCorrections = modules.put(CorrectionProcessor.class, new CorrectionProcessor(message -> {}));
    savedLogging = modules.put(PacketLogging.class, new PacketLogging() {
      @Override
      public void logSystemMessage(User target, Supplier<String> message) {
        diagnostics.add(message.get());
      }
    });
    world = createWorld();
    field(Bukkit.class, "server").set(null, Proxy.newProxyInstance(Server.class.getClassLoader(), new Class<?>[]{Server.class},
      (proxy, method, args) -> {
        if (method.getName().equals("getPlayer") && CALLERS.walk(frames -> frames.anyMatch(frame ->
          frame.getDeclaringClass() == ViolationProcessor.class && frame.getMethodName().equals("processViolation")))) {
          reports++;
        }
        if (method.getName().equals("getWorlds")) {
          return List.of(world);
        }
        return null;
      }));
  }

  @AfterEach
  void tearDown() throws Exception {
    try {
      linker.disable();
      if (binding != null) {
        binding.close();
      }
      channel.finishAndReleaseAll();
    } finally {
      field(Bukkit.class, "server").set(null, savedServer);
      if (modules != null) {
        restoreModule(PhysicsTestRecorder.class, savedRecorder);
        restoreModule(ViolationProcessor.class, savedProcessor);
        restoreModule(CorrectionProcessor.class, savedCorrections);
        restoreModule(PacketLogging.class, savedLogging);
        restoreModule(TrustFactorService.class, savedTrustFactors);
      }
      field(MinecraftVersion.class, "currentVersion").set(null, savedVersion);
    }
  }

  void setTrustFactors(TrustFactorService service) {
    modules.put(TrustFactorService.class, service);
  }

  private void restoreModule(Class<?> type, Object saved) {
    if (saved == null) {
      modules.remove(type);
    } else {
      modules.put(type, saved);
    }
  }

  PacketReceiveEvent acknowledge(User user, int id) {
    MutableTeleportAcceptPacket accept = packet(user, TELEPORT_ACCEPT);
    accept.setTeleportId(id);
    return receive(user, TELEPORT_ACCEPT, accept);
  }

  World createWorld() {
    return EMPTY_WORLD;
  }

  User user(int protocol) {
    return user(protocol, BlockCaches.emptyCache());
  }

  // A JDK proxy reuses its generated class across large parameter sweeps. State stays per player.
  private Player createPlayer() {
    UUID id = UUID.randomUUID();
    var inventory = new MockEmptyInventory();
    var metadata = new HashMap<String, MetadataValue>();
    return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "getUniqueId" -> id;
        case "getName" -> "TESTPLAYER";
        case "getEntityId" -> 100000;
        case "getInventory" -> inventory;
        case "getHealth" -> 20.0;
        case "getFoodLevel" -> foodLevel;
        case "getSaturation" -> 5.0F;
        case "getFlySpeed", "getWalkSpeed" -> 0.2F;
        case "getLevel", "getTotalExperience" -> 0;
        case "getFallDistance", "getExp" -> 0.0F;
        case "getGameMode" -> org.bukkit.GameMode.SURVIVAL;
        case "getAllowFlight", "isFlying", "isSprinting", "isSneaking", "isSleeping", "isDead", "isOnGround" -> false;
        case "getActivePotionEffects" -> List.of();
        case "setMetadata" -> metadata.put((String) args[0], (MetadataValue) args[1]);
        case "hasMetadata" -> metadata.containsKey(args[0]);
        case "getMetadata" -> metadata.containsKey(args[0]) ? List.of(metadata.get(args[0])) : List.of();
        case "updateInventory" -> null;
        case "getWorld" -> world;
        case "getLocation" -> new Location(world, 0, 64, 0);
        case "getMainHand" -> throw new AssertionError("Settings must come from the client packet");
        case "hashCode" -> id.hashCode();
        case "equals" -> proxy == args[0];
        case "toString" -> "Test player " + id;
        default -> throw new UnsupportedOperationException(method.toString());
      });
  }

  User user(int protocol, BlockCache cache) {
    return UserFactory.createTestUserFor(createPlayer(), (ignored, method) -> switch (method) {
      case "protocolVersion" -> protocol;
      case "latency" -> 0;
      case "trustFactor" -> TrustFactor.YELLOW;
      case "justJoined" -> false;
      case "blockCache" -> cache;
      case "binding" -> binding;
      default -> null;
    });
  }

  static <T extends Packet> T packet(User user, Client type) {
    return WirePackets.createPlayPacket(type, user.protocolVersion());
  }

  void linkPlayerActions() throws ReflectiveOperationException {
    linker.linkSubscription(new OneForAll<>(new MovementDispatcher()), MovementDispatcher.class.getMethod(
      "receiveEntityActionPacket", User.class, PlayerActionPacket.class, Cancellable.class));
  }

  PacketReceiveEvent playerAction(User user, PlayerAction action) {
    MutablePlayerActionPacket command = packet(user, ENTITY_ACTION_IN);
    command.setPlayerAction(action);
    return receive(user, ENTITY_ACTION_IN, command);
  }

  void requestRespawn(User user) {
    MutableClientCommandPacket command = packet(user, CLIENT_COMMAND);
    command.setCommand(ClientCommand.PERFORM_RESPAWN);
    assertFalse(receive(user, CLIENT_COMMAND, command).isCancelled());
  }

  List<Packet> sendRespawn(User user, boolean cancelled) {
    MutableRespawnPacket packet = WirePackets.createPlayPacket(RESPAWN, user.protocolVersion());
    packet.setGameModeId(GameMode.SURVIVAL.id());
    var sent = PacketEventBus.dispatch(new PacketSendEvent(user, packet, cancelled));
    assertEquals(!cancelled, sent.contains(packet));
    return sent;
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

  static <T extends Check> T enabledCheck(Class<T> type) throws ReflectiveOperationException {
    T instance = type.cast(ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(type, Object.class.getConstructor()).newInstance());
    field(Check.class, "enabled").set(instance, true);
    var config = new CheckConfiguration(instance);
    config.setSettings(Map.of());
    field(Check.class, "checkConfiguration").set(instance, config);
    return instance;
  }

  static Field field(Class<?> owner, String name) throws NoSuchFieldException {
    var field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }
}

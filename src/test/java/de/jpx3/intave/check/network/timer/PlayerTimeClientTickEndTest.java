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

package de.jpx3.intave.check.network.timer;

import de.jpx3.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.block.cache.MockFullBlockStaticPlane;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.CheckPart;
import de.jpx3.intave.check.CheckStatistics;
import de.jpx3.intave.check.CheckViolationLevelDecrementer;
import de.jpx3.intave.check.MetaCheckPart;
import de.jpx3.intave.check.network.Timer;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.linker.OneForAll;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.violation.ViolationProcessor;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.ClientTickEndPacket;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.PositionMoveRotation;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.event.player.PlayerJoinEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.CLIENT_TICK_END;
import static de.jpx3.intave.packet.contract.PacketType.Client.FINISH_CONFIGURATION;
import static org.junit.jupiter.api.Assertions.*;

final class PlayerTimeClientTickEndTest {
  private static final long TICK_NANOS = TimeUnit.MILLISECONDS.toNanos(50);

  private NativeFeedbackTestSupport feedback;
  private Timer timerCheck;
  private PlayerTime check;
  private Server savedServer;
  private Map<Class<?>, Object> modules;
  private Object savedProcessor;
  private int reports;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() throws Exception {
    feedback = new NativeFeedbackTestSupport();
    var factory = ReflectionFactory.getReflectionFactory();
    timerCheck = (Timer) factory.newConstructorForSerialization(Timer.class, Object.class.getConstructor()).newInstance();
    setField(Check.class, timerCheck, "checkName", "Timer");
    setField(Check.class, timerCheck, "configurationKey", "timer");
    setField(Check.class, timerCheck, "statistics", new CheckStatistics());
    setField(Check.class, timerCheck, "perTrustFactorStatistics", new EnumMap<>(TrustFactor.class));
    setField(Timer.class, timerCheck, "blinkLimit", -1);
    var decrementer = new CheckViolationLevelDecrementer(timerCheck, 0.2);
    setField(Timer.class, timerCheck, "decrementer", decrementer);

    check = (PlayerTime) factory.newConstructorForSerialization(PlayerTime.class, Object.class.getConstructor()).newInstance();
    setField(CheckPart.class, check, "parentCheck", timerCheck);
    setField(MetaCheckPart.class, check, "metaClass", PlayerTime.PlayerTimeMeta.class);
    setField(PlayerTime.class, check, "decrementer", decrementer);
    feedback.linker.linkSubscriptionsIn(check);

    var pool = field(Modules.class, "pool").get(null);
    modules = (Map<Class<?>, Object>) field(pool.getClass(), "moduleClassMappings").get(pool);
    savedProcessor = modules.put(ViolationProcessor.class, new ViolationProcessor());
    savedServer = Bukkit.getServer();
    var defaultWorld = FakeWorldFactory.createWorld((m, a) -> null);
    field(Bukkit.class, "server").set(null, Proxy.newProxyInstance(Server.class.getClassLoader(), new Class<?>[]{Server.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "getPlayer" -> {
          reports++;
          yield null;
        }
        case "getWorlds" -> List.of(defaultWorld);
        default -> null;
      }));
  }

  @AfterEach
  void tearDown() throws Exception {
    field(Bukkit.class, "server").set(null, savedServer);
    if (savedProcessor == null) modules.remove(ViolationProcessor.class);
    else modules.put(ViolationProcessor.class, savedProcessor);
    feedback.close();
  }

  @Test
  void modernClientsTrackBalanceOnClientTickEndInsteadOfMovement() throws Exception {
    for (int protocol : new int[]{768, 777}) {
      reports = 0;
      try (var client = new Client(protocol)) {
        var timer = metaOf(client);
        var movement = client.user.meta().movement();
        Position home = new Position(5, 64, -3);
        movement.setVerifiedLastPosition(home, "test");
        timer.gameJoinReceived = true;
        long startTime = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(500);
        timer.time = startTime;
        timer.queuedLimit = startTime - TICK_NANOS;

        // Multiple movement packets on 1.21.2+ must not advance or flag the balance clock.
        check.receiveMovement(client.user);
        check.receiveMovement(client.user);
        assertEquals(startTime, timer.time);
        assertEquals(0, reports);
        assertTrue(client.teleports.isEmpty());

        // Stationary client_tick_end advances the clock, updates limitToBeApplied, and flags.
        client.receiveClientTickEnd();
        assertEquals(timer.queuedLimit, timer.limitToBeApplied);
        assertEquals(startTime + TICK_NANOS - TimeUnit.MILLISECONDS.toNanos(10), timer.time);
        assertEquals(1, reports);
        assertFalse(movement.invalidMovement, "client_tick_end flags outside a movement packet");
        assertEquals(List.of(home), client.teleports);
      }
    }
  }

  @Test
  void modernClientSetbackUsesPreTickPositionAndClearsAfterTick() throws Exception {
    try (var client = new Client(777)) {
      var timer = metaOf(client);
      var movement = client.user.meta().movement();
      Position beforeMove = new Position(1, 64, 2);
      Position afterMove = new Position(2, 64, 2);
      movement.setVerifiedLastPosition(beforeMove, "before");
      timer.gameJoinReceived = true;
      timer.time = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(500);

      // MovementDispatcher invokes receiveMovement before physics commits the new verified position.
      check.receiveMovement(client.user);
      movement.setVerifiedLastPosition(afterMove, "after");
      client.receiveClientTickEnd();
      assertEquals(1, reports);
      assertEquals(List.of(beforeMove), client.teleports);

      // A later stationary tick_end flag must fall back to the current verified position, not the old pre-tick one.
      timer.time = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(500);
      client.receiveClientTickEnd();
      assertEquals(2, reports);
      assertEquals(List.of(beforeMove, afterMove), client.teleports);
    }
  }

  @Test
  void legacyClientsKeepUsingMovementAndExemptVehicles() throws Exception {
    for (int protocol : new int[]{47, 767}) {
      reports = 0;
      try (var client = new Client(protocol)) {
        var timer = metaOf(client);
        var movement = client.user.meta().movement();
        Position pos = new Position(3, 70, 4);
        movement.setVerifiedLastPosition(pos, "test");
        timer.gameJoinReceived = true;
        long startTime = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(500);
        timer.time = startTime;
        timer.queuedLimit = startTime - TICK_NANOS;

        check.receiveMovement(client.user);
        assertEquals(1, reports);
        assertTrue(movement.invalidMovement);
        assertEquals(List.of(pos), client.teleports);
        assertEquals(startTime + TICK_NANOS - TimeUnit.MILLISECONDS.toNanos(10), timer.time);

        // Mounted legacy players remain excluded while still propagating queuedLimit.
        movement.invalidMovement = false;
        movement.restoreRecordedVehicle(new Entity(99, null, false));
        long mountedTime = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(500);
        long queued = mountedTime - TICK_NANOS;
        timer.time = mountedTime;
        timer.queuedLimit = queued;
        check.receiveMovement(client.user);
        assertEquals(1, reports);
        assertEquals(mountedTime, timer.time);
        assertEquals(queued, timer.limitToBeApplied);
      }
    }
  }

  @Test
  void modernClientsDetectTimerAndBlinkInVehiclesWithoutTeleporting() throws Exception {
    setField(Timer.class, timerCheck, "blinkLimit", 60);
    for (int protocol : new int[]{768, 777}) {
      reports = 0;
      try (var client = new Client(protocol)) {
        var timer = metaOf(client);
        var movement = client.user.meta().movement();
        movement.setVerifiedLastPosition(new Position(10, 64, 10), "seat");
        movement.restoreRecordedVehicle(new Entity(77, null, false));
        timer.gameJoinReceived = true;

        long ahead = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(500);
        timer.time = ahead;
        client.receiveClientTickEnd();
        assertEquals(1, reports);
        assertTrue(timer.lastTimerFlag > 0);
        assertEquals(ahead + TICK_NANOS - TimeUnit.MILLISECONDS.toNanos(10), timer.time);
        assertTrue(client.teleports.isEmpty(), "Passengers ignore position teleports on vanilla clients");
        assertFalse(movement.invalidMovement);

        // Blink detection also flags while mounted without attempting a passenger teleport.
        timer.time = System.nanoTime() - TimeUnit.SECONDS.toNanos(10);
        client.receiveClientTickEnd();
        assertEquals(2, reports);
        assertTrue(timer.inTeleport);
        assertTrue(client.teleports.isEmpty());
      }
    }
  }

  @Test
  void modernClientsExcludeDeadTeleportCreativeAndSpectatorAndAdvanceLimit() throws Exception {
    var dispatcher = new MovementDispatcher();
    feedback.linker.linkSubscription(new OneForAll<>(dispatcher), MovementDispatcher.class.getMethod(
      "receiveClientTickEnd", User.class, ClientTickEndPacket.class));

    try (var client = new Client(777)) {
      var timer = metaOf(client);
      var movement = client.user.meta().movement();
      var abilities = client.user.meta().abilities();
      Position before = new Position(1, 64, 1);
      Position after = new Position(9, 64, 9);
      movement.setVerifiedLastPosition(before, "before");
      timer.gameJoinReceived = true;

      // Dead player on DeathScreen still sends client_tick_end; exclude it and clear pre-tick position.
      client.dead = true;
      check.receiveMovement(client.user);
      movement.setVerifiedLastPosition(after, "after");
      long base = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(500);
      timer.time = base;
      timer.queuedLimit = 1001L;
      client.receiveClientTickEnd();
      assertEquals(base, timer.time);
      assertEquals(1001L, timer.limitToBeApplied);
      assertEquals(0, reports);
      client.dead = false;

      // Creative mode excluded.
      abilities.setGameMode(GameMode.CREATIVE);
      timer.queuedLimit = 1002L;
      client.receiveClientTickEnd();
      assertEquals(base, timer.time);
      assertEquals(1002L, timer.limitToBeApplied);
      assertEquals(0, reports);

      // Spectator mode excluded.
      abilities.setGameMode(GameMode.SPECTATOR);
      timer.queuedLimit = 1003L;
      client.receiveClientTickEnd();
      assertEquals(base, timer.time);
      assertEquals(1003L, timer.limitToBeApplied);
      assertEquals(0, reports);
      abilities.setGameMode(GameMode.SURVIVAL);

      // Teleport tick: PlayerTime runs before MovementDispatcher.receiveClientTickEnd, so ticksPast(TELEPORT) == 0.
      movement.activeTick(TELEPORT);
      timer.queuedLimit = 1004L;
      client.receiveClientTickEnd();
      assertEquals(base, timer.time);
      assertEquals(1004L, timer.limitToBeApplied);
      assertEquals(0, reports);
      assertEquals(1, movement.ticksPast(TELEPORT));

      // The next tick_end runs normally and uses current verified position (old preTickPosition was cleared).
      timer.time = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(500);
      client.receiveClientTickEnd();
      assertEquals(1, reports);
      assertEquals(List.of(after), client.teleports);
    }
  }

  @Test
  void modernClientsCanConfirmMissedWireLoginViaClientTickEnd() throws Exception {
    try (var client = new Client(777)) {
      var timer = metaOf(client);
      setField(Binding.class, client.binding, "connectionState", ConnectionState.CONFIGURATION);
      client.bukkitJoin(check);
      assertNull(client.channel.readOutbound());
      client.acknowledge(ConnectionState.CONFIGURATION, FINISH_CONFIGURATION);

      client.receiveClientTickEnd();
      var fallback = client.readFeedback();
      client.receiveClientTickEnd();
      assertNull(client.channel.readOutbound());
      assertFalse(timer.gameJoinReceived);
      assertFalse(client.receive(fallback));
      assertTrue(timer.gameJoinReceived);
    }
  }

  @Test
  void modernClientsDetectStationaryBlinkAndTeleport() throws Exception {
    setField(Timer.class, timerCheck, "blinkLimit", 60);
    try (var client = new Client(777)) {
      var timer = metaOf(client);
      Position pos = new Position(7, 65, -2);
      client.user.meta().movement().setVerifiedLastPosition(pos, "standing");
      timer.gameJoinReceived = true;
      timer.time = System.nanoTime() - TimeUnit.SECONDS.toNanos(10);

      client.receiveClientTickEnd();
      assertEquals(1, reports);
      assertTrue(timer.inTeleport);
      assertEquals(List.of(pos), client.teleports);
    }
  }

  private static PlayerTime.PlayerTimeMeta metaOf(Client client) {
    return (PlayerTime.PlayerTimeMeta) client.user.checkMetadata(PlayerTime.PlayerTimeMeta.class);
  }

  private static final class Client implements AutoCloseable {
    final EmbeddedChannel channel = new EmbeddedChannel();
    final Binding binding;
    final User user;
    final int protocol;
    final List<Position> teleports = new ArrayList<>();
    boolean dead;

    Client(int protocol) throws Exception {
      this.protocol = protocol;
      channel.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
      channel.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
      binding = Binding.bind(channel);
      var world = FakeWorldFactory.createWorld((method, args) -> null);
      UUID id = UUID.randomUUID();
      var player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
        case "getUniqueId" -> id;
        case "getWorld" -> world;
        case "getLocation" -> new Location(world, 0, 64, 0);
        case "isDead" -> dead;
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
        if (method.getName().equals("teleport") && args != null && args.length > 0) {
          if (args[0] instanceof Position position) {
            teleports.add(position);
            return null;
          }
          if (args[0] instanceof PositionMoveRotation change) {
            teleports.add(change.position());
            return null;
          }
        }
        return method.invoke(delegate, args);
      });
      setField(Binding.class, binding, "user", user);
      setField(Binding.class, binding, "protocolVersion", protocol);
      setField(Binding.class, binding, "connectionState", PLAY);
      int delimiter = PacketTypeRegistries.clientbound().idOf(PLAY, PacketType.Server.BUNDLE_DELIMITER, protocol);
      if (delimiter >= 0) {
        setField(Binding.class, binding, "bundleDelimiterId", delimiter);
        setField(Binding.class, binding, "bundleDelimiter", WirePackets.createPlayPacket(PacketType.Server.BUNDLE_DELIMITER, protocol));
      }
    }

    void bukkitJoin(PlayerTime check) {
      var player = user.player();
      UserRepository.manuallyRegisterUser(player, user);
      try {
        check.on(new PlayerJoinEvent(player, ""));
      } finally {
        UserRepository.unregisterUser(player);
      }
    }

    void receiveClientTickEnd() {
      Packet packet = WirePackets.createPlayPacket(CLIENT_TICK_END, protocol);
      assertTrue(receive(new PacketReceiveEvent(user, packet)));
    }

    void acknowledge(ConnectionState state, PacketType.Client type) {
      int id = PacketTypeRegistries.serverbound().idOf(state, type, protocol);
      assertTrue(id >= 0);
      ByteBuf packet = channel.alloc().buffer();
      VARINT.encode(packet, id);
      assertTrue(channel.writeInbound(packet));
      channel.<ByteBuf>readInbound().release();
    }

    PacketReceiveEvent readFeedback() {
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

    boolean receive(PacketReceiveEvent reply) {
      ByteBuf bytes = channel.alloc().buffer();
      WirePackets.encodePacket(PLAY, reply.packet(), protocol, bytes);
      boolean forwarded = channel.writeInbound(bytes);
      if (forwarded) channel.<ByteBuf>readInbound().release();
      return forwarded;
    }

    @Override
    public void close() {
      binding.close();
      channel.finishAndReleaseAll();
    }
  }

  private static Field field(Class<?> owner, String name) throws NoSuchFieldException {
    Field field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }

  private static void setField(Class<?> owner, Object object, String name, Object value) throws ReflectiveOperationException {
    field(owner, name).set(object, value);
  }
}

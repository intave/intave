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

package de.jpx3.intave.check.interaction.scaffold;

import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.CheckConfiguration;
import de.jpx3.intave.check.CheckPart;
import de.jpx3.intave.check.interaction.Scaffold;
import de.jpx3.intave.check.interaction.scaffold.clicking.Stability;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packet.PlayerPacketEventSubscriber;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.module.violation.ViolationProcessor;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerActionPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerMovement;
import de.jpx3.intave.packet.contract.mutable.MutableUseItemOnPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.*;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import io.netty.buffer.Unpooled;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static de.jpx3.intave.check.movement.environment.MoveMetric.BLOCK_PLACEMENT;
import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static org.junit.jupiter.api.Assertions.*;

final class PlacementAnalysisPacketTest {
  private final PacketPerfectSubscriptionLinker linker = new PacketPerfectSubscriptionLinker();
  private final List<CheckPart<?>> parts = new ArrayList<>();
  private MinecraftVersion savedVersion;
  private Scaffold check;
  private int reports;

  @BeforeEach
  void setUp() throws Exception {
    savedVersion = (MinecraftVersion) field(MinecraftVersion.class, "currentVersion").get(null);
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    // Supply the configuration normally read from the running Bukkit plugin, then use its real delegates.
    check = (Scaffold) ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(Scaffold.class, Object.class.getConstructor()).newInstance();
    field(Check.class, "enabled").set(check, true);
    field(Check.class, "checkParts").set(check, parts);
    var config = new CheckConfiguration(check);
    config.setSettings(Map.of());
    field(Check.class, "checkConfiguration").set(check, config);
    check.setupSubChecks();
    linker.linkSubscriptionsIn(check);
    parts.forEach(linker::linkSubscriptionsIn);
  }

  @AfterEach
  void tearDown() throws Exception {
    linker.disable();
    field(MinecraftVersion.class, "currentVersion").set(null, savedVersion);
  }

  @Test
  void samplesExistingMovementMetadataAndKeepsPlayerHistoriesSeparate() throws Exception {
    User user = user(776);
    User other = user(776);
    var movement = user.meta().movement();
    var sharp = part(SharpRotation.class, user);
    field(SharpRotation.class, "lastBlockPlacement").setLong(sharp, System.currentTimeMillis());
    movement.setRotation(180, 15);
    movement.setLastRotation(Rotation.zero());
    look(user, LOOK, 17, true);
    assertEquals(0L, field(SharpRotation.class, "sharpRotations").getLong(sharp));
    look(user, LOOK, 17, false);
    receive(user, FLYING);
    movement.setLastRotation(movement.rotation());
    look(user, POSITION_LOOK, 30, false);
    assertEquals(1L, field(SharpRotation.class, "sharpRotations").getLong(sharp));
    receive(user, VEHICLE_MOVE);
    var angles = field(AngleSnap.class, "rotationHistory");
    var angleSnap = part(AngleSnap.class, user);
    assertEquals(List.of(), angles.get(angleSnap));
    receive(user, CLIENT_TICK_END);
    assertEquals(List.of(180f), angles.get(angleSnap));
    receive(user, CLIENT_TICK_END);
    other.meta().movement().setRotation(25, 0);
    look(other, LOOK, 12, false);
    receive(other, CLIENT_TICK_END);
    assertEquals(List.of(180f, 180f), angles.get(angleSnap));
    assertEquals(List.of(25f), angles.get(part(AngleSnap.class, other)));
    assertEquals(2, field(Snap.class, "snapAge").getInt(part(Snap.class, user)));
    var rounded = part(RoundedRotation.class, user);
    assertEquals(2, field(RoundedRotation.class, "indexBuilding").getInt(rounded)
      + field(RoundedRotation.class, "indexNotBuilding").getInt(rounded));
  }

  @Test
  void placementCountersAdvanceOncePerModernTick() throws Exception {
    User user = user(768);
    var jump = new JumpAndPlace(user, check);
    var sneak = new SneakAndPlace(user, check);
    linker.linkSubscriptionsIn(jump);
    linker.linkSubscriptionsIn(sneak);
    var constraint = part(Constraint.class, user);
    var counters = List.of(constraint, part(SmartSpeed.class, user), jump, sneak);
    user.meta().movement().keyForward = -1;
    receive(user, POSITION);
    receive(user, FLYING);
    for (var part : counters) {
      assertEquals(0, field(part.getClass(), "tickCount").getLong(part), part.getClass().getSimpleName());
    }
    receive(user, CLIENT_TICK_END);
    receive(user, CLIENT_TICK_END);
    for (var part : counters) {
      assertEquals(2, field(part.getClass(), "tickCount").getLong(part), part.getClass().getSimpleName());
    }
    assertEquals(2, field(Constraint.class, "backwardsStreak").getInt(constraint));
  }

  @Test
  void distinguishesLegacyAirClicksFromSeparateModernItemUse() throws Exception {
    User legacy = user(47);
    User modern = user(776);
    MutableUseItemOnPacket air = WirePackets.createPlayPacket(USE_ITEM_ON, 47);
    air.clearDirection();
    air.setBlockPosition(new BlockPosition(-1, -1, -1));
    receive(legacy, USE_ITEM_ON, air, false);
    receive(modern, USE_ITEM);
    for (var user : List.of(legacy, modern)) {
      assertEquals(1, field(Constraint.class, "blockClicks").getInt(part(Constraint.class, user)));
    }
    assertTrue(field(Stability.class, "lastSwing").getLong(part(Stability.class, legacy)) > 0);
    assertTrue(field(Speed.class, "lastHardFaultClick").getLong(part(Speed.class, legacy)) > 0);
    assertEquals(0, field(SmartSpeed.class, "ticksSinceHardFaultClick").getInt(part(SmartSpeed.class, legacy)));
    assertEquals(0L, field(Stability.class, "lastSwing").getLong(part(Stability.class, modern)));
    assertEquals(0L, field(Speed.class, "lastHardFaultClick").getLong(part(Speed.class, modern)));
    assertEquals(100, field(SmartSpeed.class, "ticksSinceHardFaultClick").getInt(part(SmartSpeed.class, modern)));
  }

  @Test
  void cancelledPlacementIsObservedButSkipsTheBlockRotationChecks() throws Exception {
    User legacy = user(47);
    // Exercise the cancellation guards in isolation from Bukkit world access.
    linker.disable();
    linker.linkSubscriptionsIn(part(BlockRotation.class, legacy));
    linker.linkSubscriptionsIn(part(RotationFlick.class, legacy));
    linker.linkSubscriptionsIn(part(Stability.class, legacy));
    linker.linkSubscriptionsIn(new Facing(check));
    MutableUseItemOnPacket placement = WirePackets.createPlayPacket(USE_ITEM_ON, 47);
    placement.setDirection(Direction.NORTH);
    placement.setHitPosition(new RawVector3d(0, 0.5, 1));
    receive(legacy, USE_ITEM_ON, placement, true);
    assertTrue(field(Stability.class, "lastSwing").getLong(part(Stability.class, legacy)) > 0);
    assertEquals(0L, field(BlockRotation.class, "lastPlacement").getLong(part(BlockRotation.class, legacy)));
    assertEquals(0L, field(RotationFlick.class, "lastPlacement").getLong(part(RotationFlick.class, legacy)));
  }

  @Test
  @SuppressWarnings("unchecked")
  void checksPlacementCursorBoundsForTheClientProtocol() throws Exception {
    linker.disable();
    linker.linkSubscriptionsIn(new Facing(check));
    // The real violation processor looks up the player once, then exits for an offline player.
    var server = field(Bukkit.class, "server");
    var savedServer = server.get(null);
    var pool = field(Modules.class, "pool").get(null);
    var modules = (Map<Class<?>, Object>) field(pool.getClass(), "moduleClassMappings").get(pool);
    var savedProcessor = modules.put(ViolationProcessor.class, new ViolationProcessor());
    try {
      server.set(null, Proxy.newProxyInstance(Server.class.getClassLoader(), new Class<?>[]{Server.class},
        (proxy, method, args) -> {
          if (method.getName().equals("getPlayer")) reports++;
          return null;
        }));
      for (var version : List.of(MinecraftVersions.VER1_8_0, MinecraftVersions.VER26_3)) {
        MinecraftVersion.setCurrent(version);
        for (int protocol : new int[]{47, 404, 477, 777}) {
          var user = user(protocol);
          MutableUseItemOnPacket packet = WirePackets.createPlayPacket(USE_ITEM_ON, protocol);
          packet.setDirection(Direction.NORTH);
          assertCursorReport(user, packet, new RawVector3d(0, 0.5, 1), false);
          assertCursorReport(user, packet, new RawVector3d(0.5, 1.5, 1), protocol < 477);
          assertCursorReport(user, packet, new RawVector3d(0.5, 1, 2), true);
          if (protocol >= 477) {
            assertCursorReport(user, packet, new RawVector3d(Math.nextDown(-0.5F), 0, 0), false);
            assertCursorReport(user, packet, new RawVector3d(Math.nextDown(Math.nextDown(-0.5F)), 0, 0), true);
            assertCursorReport(user, packet, new RawVector3d(0, Double.NaN, 0), true);
          }
          if (protocol == 47) {
            packet.clearDirection();
            assertCursorReport(user, packet, new RawVector3d(2, 2, 2), false);
          }
        }
      }
    } finally {
      server.set(null, savedServer);
      if (savedProcessor == null) modules.remove(ViolationProcessor.class);
      else modules.put(ViolationProcessor.class, savedProcessor);
    }
  }

  private void assertCursorReport(User user, MutableUseItemOnPacket packet, RawVector3d cursor, boolean expected) {
    int before = reports;
    packet.setHitPosition(cursor);
    receive(user, USE_ITEM_ON, packet, false);
    assertEquals(expected ? 1 : 0, reports - before, () -> "protocol " + user.protocolVersion() + ", cursor " + cursor);
  }

  @Test
  @SuppressWarnings("unchecked")
  void backSnapRequiresRecentBlockPlacementAndTeleportGrace() throws Exception {
    var server = field(Bukkit.class, "server");
    var savedServer = server.get(null);
    var pool = field(Modules.class, "pool").get(null);
    var modules = (Map<Class<?>, Object>) field(pool.getClass(), "moduleClassMappings").get(pool);
    var savedProcessor = modules.put(ViolationProcessor.class, new ViolationProcessor());
    try {
      server.set(null, Proxy.newProxyInstance(Server.class.getClassLoader(), new Class<?>[]{Server.class},
        (proxy, method, args) -> {
          if (method.getName().equals("getPlayer")) reports++;
          return null;
        }));
      for (int protocol : new int[]{47, 776}) {
        assertBackSnapReports(protocol, 100, 100, 0);
        assertBackSnapReports(protocol, 20, 100, 0);
        assertBackSnapReports(protocol, 0, 2, 0);
        assertBackSnapReports(protocol, 19, 6, 1);
        assertBackSnapReports(protocol, 0, 100, 1);
      }
    } finally {
      server.set(null, savedServer);
      if (savedProcessor == null) modules.remove(ViolationProcessor.class);
      else modules.put(ViolationProcessor.class, savedProcessor);
    }
  }

  private void assertBackSnapReports(int protocol, int placementAge, int teleportAge, int expected) {
    User user = user(protocol);
    var movement = user.meta().movement();
    movement.setPast(BLOCK_PLACEMENT, placementAge);
    movement.setPast(TELEPORT, teleportAge);
    Client tickPacket = protocol >= 768 ? CLIENT_TICK_END : FLYING;
    int before = reports;
    // Push (0, 10) -> (45, 55) -> (0, 10) into Snap's history, then trigger evaluation on the next tick.
    for (float[] rot : new float[][]{{0, 10}, {45, 55}, {0, 10}, {0, 10}}) {
      movement.setLastRotation(movement.rotation());
      movement.setRotation(rot[0], rot[1]);
      receive(user, tickPacket);
    }
    assertEquals(expected, reports - before,
      () -> "protocol=" + protocol + " placementAge=" + placementAge + " teleportAge=" + teleportAge);
  }

  @Test
  void usesExistingInferredKeysAndConsumesSneakOnce() throws Exception {
    User user = user(47);
    MutablePlayerActionPacket action = WirePackets.createPlayPacket(ENTITY_ACTION_IN, 47);
    action.setPlayerAction(PlayerAction.PRESS_SHIFT_KEY);
    receive(user, ENTITY_ACTION_IN, action, false);
    var speed = part(SmartSpeed.class, user);
    assertTrue(field(SmartSpeed.class, "startSneakInThisTick").getBoolean(speed));
    user.meta().movement().keyForward = -1;
    receive(user, POSITION);
    assertFalse(field(SmartSpeed.class, "startSneakInThisTick").getBoolean(speed));
    assertEquals(1L, field(SmartSpeed.class, "tickCount").getLong(speed));
    var constraint = part(Constraint.class, user);
    assertEquals(1, field(Constraint.class, "backwardsStreak").getInt(constraint));
    user.meta().movement().keyForward = 0;
    receive(user, FLYING);
    assertEquals(0, field(Constraint.class, "backwardsStreak").getInt(constraint));
  }

  private <T> T part(Class<T> type, User user) {
    return parts.stream().filter(PlayerPacketEventSubscriber.class::isInstance)
      .map(part -> ((PlayerPacketEventSubscriber) part).packetSubscriberFor(user))
      .filter(type::isInstance).map(type::cast).findFirst().orElseThrow();
  }

  private User user(int protocol) {
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    var id = UUID.randomUUID();
    var fake = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    });
    // FakePlayerFactory assigns the same UUID to every instance. The real delegates key their state by UUID.
    var player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
      (proxy, method, args) -> method.getName().equals("getUniqueId") ? id : method.invoke(fake, args));
    var user = UserFactory.createTestUserFor(player, protocol);
    user.meta().movement().setPast(TELEPORT, 100);
    return user;
  }

  private void look(User user, Client type, float yaw, boolean cancelled) {
    var packet = (Packet & MutablePlayerMovement) WirePackets.createPlayPacket(type, user.protocolVersion());
    packet.setRotation(new Rotation(yaw, 15));
    receive(user, type, packet, cancelled);
  }

  private void receive(User user, Client type) {
    receive(user, type, WirePackets.createPlayPacket(type, user.protocolVersion()), false);
  }

  private void receive(User user, Client type, Packet packet, boolean cancelled) {
    var bytes = Unpooled.buffer();
    try {
      WirePackets.encodePacket(PLAY, packet, user.protocolVersion(), bytes);
      var decoded = WirePackets.decodeServerboundPacket(PLAY, user.protocolVersion(), bytes);
      var event = new PacketReceiveEvent(user, decoded, cancelled);
      PacketEventBus.dispatch(event);
      assertFalse(event.dirty(), type.name());
      assertEquals(cancelled, event.isCancelled());
    } finally {
      bytes.release();
    }
  }

  private static Field field(Class<?> owner, String name) throws NoSuchFieldException {
    Field field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }
}

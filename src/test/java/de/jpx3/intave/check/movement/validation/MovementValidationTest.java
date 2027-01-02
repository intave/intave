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

package de.jpx3.intave.check.movement.validation;

import ac.intave.access.event.CorrectionType;
import de.jpx3.intave.config.ConfigSection;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.tracker.entity.CamelEntity;
import de.jpx3.intave.module.tracker.entity.HorseEntity;
import de.jpx3.intave.module.tracker.entity.ItemSteeredEntity;
import de.jpx3.intave.module.tracker.entity.Mountable;
import de.jpx3.intave.module.tracker.entity.StriderEntity;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.IntavePlugin;
import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.block.access.VolatileBlockAccess;
import de.jpx3.intave.block.cache.MockFullBlockStaticPlane;
import de.jpx3.intave.check.CheckService;
import de.jpx3.intave.check.movement.Movement;
import de.jpx3.intave.check.movement.branch.MovementSearchBranch;
import de.jpx3.intave.check.movement.branch.MovementSearchBranchers;
import de.jpx3.intave.check.movement.branch.MovementSearchInput;
import de.jpx3.intave.check.movement.config.MovementConfiguration;
import de.jpx3.intave.check.movement.environment.MoveMetric;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.check.movement.evaluation.DefaultSimulationEvaluator;
import de.jpx3.intave.check.movement.evaluation.EvaluationTag;
import de.jpx3.intave.check.movement.search.TickSearch;
import de.jpx3.intave.check.movement.simulator.Simulation;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.check.movement.update.Reduce;
import de.jpx3.intave.config.ConfigurationService;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.module.dispatch.AttackDispatcher;
import de.jpx3.intave.module.correction.CorrectionListener;
import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.linker.OneForAll;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscriptionLinker;
import de.jpx3.intave.module.linker.nayoro.NayoroEventSubscriptionLinker;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.module.tracker.player.PlayerHandTracker;
import de.jpx3.intave.module.trustfactor.TrustFactorTestSupport;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.mutable.MutableEntityUsePacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityVelocityPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerMovement;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerLookPacket;
import de.jpx3.intave.packet.contract.mutable.MutableUseItemPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.client.ClientTickEndWirePacket;
import de.jpx3.intave.packet.wire.entity.AddEntityMotionWirePacket;
import de.jpx3.intave.packet.wire.entity.AttackEntityWirePacket;
import de.jpx3.intave.packet.wire.entity.EntityStatusWirePacket;
import de.jpx3.intave.packet.wire.item.HeldItemSlotWirePacket;
import de.jpx3.intave.player.attribute.AttributeModifier;
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.player.collider.complex.SimulationResult;
import de.jpx3.intave.search.Searcher;
import de.jpx3.intave.share.EntityUseAction;
import de.jpx3.intave.share.HitboxSize;
import de.jpx3.intave.share.Input;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.MovementCorrection;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.PositionMoveRotation;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.ConnectionMetadata.ClientChunkState;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ProtocolVersions;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Server;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.RepetitionInfo;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static de.jpx3.intave.player.inventory.PlayerInventoryTestSupport.setHotbarItem;
import static org.junit.jupiter.api.Assertions.*;

final class MovementValidationTest {
  private static final double FIRST_FALL_Y = -0.08D * 0.98F;
  private static final double JUMP_Y = 0.42F;
  private static final Input JUMP = Input.none().withKeysSetTo(0, 0, true, false, false);

  private final IntavePlugin previousPlugin = IntavePlugin.singletonInstance();
  private final List<String> messages = new ArrayList<>();
  private final List<MovementCorrection> corrections = new ArrayList<>();
  private final MockFullBlockStaticPlane cache = new MockFullBlockStaticPlane();
  private NativeFeedbackTestSupport modules;
  private Movement check;
  private MovementValidation validation;
  private User user;
  private int serverFoodLevel = 20;

  @BeforeEach
  void setUp() throws Exception {
    modules = new NativeFeedbackTestSupport();
    modules.register(new PacketLogging());
    createUser(774);

    var plugin = ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(IntavePlugin.class, Object.class.getConstructor()).newInstance();
    var config = new ConfigurationService();
    field(ConfigurationService.class, "configuration").set(config, new ConfigSection());
    field(IntavePlugin.class, "configService").set(plugin, config);
    field(IntavePlugin.class, "singletonInstance").set(null, plugin);
    check = new Movement();
  }

  private void createUser(int protocol) {
    var world = FakeWorldFactory.createWorld((name, args) -> switch (name) {
      case "isChunkLoaded" -> true;
      case "getMinHeight" -> 0;
      case "getMaxHeight" -> 256;
      case "getBlockAt" -> VolatileBlockAccess.fakeBlockAccess(user,
        new Location(user.player().getWorld(), (int) args[0], (int) args[1], (int) args[2]));
      default -> null;
    });
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "isOnline" -> true;
      case "getFoodLevel" -> serverFoodLevel;
      case "getLocation" -> new Location(world, 4, 64, 4);
      default -> null;
    });
    User base = UserFactory.createTestUserFor(player, (u, key) -> switch (key) {
      case "protocolVersion" -> protocol;
      case "justJoined" -> false;
      case "trustFactor" -> TrustFactor.RED;
      case "blockCache" -> cache;
      default -> null;
    });
    user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "binding" -> base.binding();
        case "receives" -> args[0] == MessageChannel.DEBUG_MOVEMENT;
        case "sendMessage" -> messages.add((String) args[0]);
        case "sendExperienceLevel" -> null;
        case "movementCorrection" -> {
          if (args[0] instanceof MovementCorrection correction) {
            corrections.add(correction);
          } else if (args[0] instanceof PositionMoveRotation change) {
            corrections.add(new MovementCorrection(change, false));
          }
          yield null;
        }
        default -> method.invoke(base, args);
      });
    user.meta().connection().pendingClientChunkLoad(0, 0).run();
    var movement = user.meta().movement();
    movement.setSimulator(Simulators.PLAYER);
    for (var metric : MoveMetric.values()) movement.setPast(metric, 120);
  }

  @AfterEach
  void tearDown() throws Exception {
    field(IntavePlugin.class, "singletonInstance").set(null, previousPlugin);
    modules.close();
  }

  @Test
  void invalidMoveWithAppliedReduceGainsExtraInternalVL() {
    var violations = user.meta().violationLevel();
    moveAfterAttack(true, 0.1, 0.095386);

    assertEquals(50, violations.physicsVL);
    assertEquals(8 * (3 * 0.035386) - 0.002, violations.physicsOffset, 1e-6);
    assertTrue(violations.violationLevel.isEmpty());
  }

  @Test
  void missedAttackSlowdownOnGroundReachesInternalCapBelowOffsetThreshold() {
    cache.horizontalFill(63);
    var violations = user.meta().violationLevel();
    violations.physicsVL = 22.3;

    // The reduction predicts 0.18 blocks. A 0.024 error keeps the weighted offset below 0.7.
    moveAfterAttack(true, 0.3, 0.204);

    assertEquals(150, violations.physicsVL);
    assertEquals(8 * (3 * 0.024) - 0.001, violations.physicsOffset, 1e-6);
    assertTrue(messages.getLast().contains("+200.0(H15.0V0.0)"), messages::getLast);
    assertTrue(violations.violationLevel.isEmpty());
  }

  private void enableMovementReports() throws Exception {
    enableMovementReports("SILENT");
  }

  private void enableMovementReports(String mitigation) throws Exception {
    var plugin = IntavePlugin.singletonInstance();
    modules.register(TrustFactorTestSupport.withSettings((key, factor) -> 100));
    plugin.settings().set("check.movement.mitigation", mitigation);
    plugin.settings().set("check.movement.refresh-nearby-blocks-on-detection", false);
    check = new Movement();
    cache.horizontalFill(63);
  }

  @Test
  void fallingBeforeTheTeleportFloorArrivesIsCorrectedWithoutReportingACollision() throws Exception {
    checkTeleportFloor(ClientChunkState.UNLOADED, 1, new Motion(0, FIRST_FALL_Y, 0), false);
  }

  @Test
  void fallingWhileTheTeleportFloorIsPendingDoesNotAccumulateOffset() throws Exception {
    checkTeleportFloor(ClientChunkState.PENDING, 1, new Motion(0, FIRST_FALL_Y, 0), false);
  }

  @Test
  void fallingThroughAnUnconfirmedTeleportFloorUsesThePlayersAirDrag() throws Exception {
    MinecraftVersion.setCurrent(new MinecraftVersion("1.8.8"));
    createUser(ProtocolVersions.VER_26_4);
    user.meta().abilities().modifyBaseValue(AttributeType.AIR_DRAG_MODIFIER, 0.0D);
    assertTeleportFall(ClientChunkState.PENDING, 1, new Motion(0, -0.08D, 0), false, modules.captureReports());
  }

  @Test
  void fallingThroughAnAcknowledgedTeleportFloorStillReportsACollision() throws Exception {
    checkTeleportFloor(ClientChunkState.LOADED, 1, new Motion(0, FIRST_FALL_Y, 0), true);
  }

  @Test
  void fallingFasterThanGravityThroughAnUnconfirmedTeleportFloorStillReportsACollision() throws Exception {
    checkTeleportFloor(ClientChunkState.UNLOADED, 1, new Motion(0, -0.16, 0), true);
  }

  @Test
  void unexpectedSidewaysMotionThroughAnUnconfirmedTeleportFloorStillReportsACollision() throws Exception {
    checkTeleportFloor(ClientChunkState.UNLOADED, 1, new Motion(0.01, FIRST_FALL_Y, 0), true);
  }

  @Test
  void matchingMotionIntoAnUnconfirmedWallAndFloorIsCorrectedSilently() throws Exception {
    MinecraftVersion.setCurrent(new MinecraftVersion("1.8.8"));
    createUser(ProtocolVersions.VER_26_3);
    enableMovementReports("AGGRESSIVE");
    var reports = modules.captureReports();
    var movement = user.meta().movement();
    cache.setStone(5, 64, 4);
    Position destination = new Position(5.0 - movement.width() / 2.0, 64, 4.5);
    movement.setVerifiedLastPosition(destination.add(64, 0, 0), "before teleport");
    user.meta().connection().pendingClientChunkLoad(0, 0);
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      movement.applyTeleportMovement(PositionMoveRotation.withoutMotion(destination, Rotation.zero()), false);
      moveAtSpawn(destination);
      Motion motion = new Motion(0.125, FIRST_FALL_Y, 0);
      movement.clearPostTickMotionCandidates();
      movement.setBaseMotion(motion);
      moveAtSpawn(destination.add(motion));
      assertEquals(1, corrections.size());
      assertEquals(destination, corrections.getFirst().change().position());
      assertTrue(reports.isEmpty());
      assertEquals(0, user.meta().violationLevel().physicsOffset);
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  @Test
  void lateMovementAfterCheckResetDoesNotReportOrCorrect() throws Exception {
    checkMovementDuringShutdown(false);
  }

  @Test
  void checkResetDuringPlayerLookupDoesNotFailOrCorrectTheMove() throws Exception {
    checkMovementDuringShutdown(true);
  }

  @Test
  void finalGroundReportCorrectsAnActiveFallingPlayer() throws Exception {
    var reports = modules.captureReports();
    var packet = fallingPlayerGroundClaim();
    PacketEventBus.dispatch(new PacketReceiveEvent(user, packet));
    assertEquals(1, reports.size());
    assertFalse(packet.onGround());
  }

  private MutablePlayerLookPacket fallingPlayerGroundClaim() throws Exception {
    var dispatcher = new MovementDispatcher();
    field(MovementDispatcher.class, "physicsCheck").set(dispatcher, check);
    modules.linker.linkSubscription(new OneForAll<>(dispatcher), MovementDispatcher.class.getMethod(
      "receiveFinalMovement", User.class, MutablePlayerMovement.class, Cancellable.class));
    var movement = user.meta().movement();
    movement.setOnGround(false);
    movement.artificialFallDistance = 4;
    MutablePlayerLookPacket packet = WirePackets.createPlayPacket(PacketType.Client.LOOK, user.protocolVersion());
    packet.setOnGround(true);
    return packet;
  }

  @Test
  void finalGroundReportStopsWhenChecksResetDuringPlayerLookup() throws Exception {
    var reports = captureMovementReports(true);
    var packet = fallingPlayerGroundClaim();
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      PacketEventBus.dispatch(new PacketReceiveEvent(user, packet));
      assertEquals(1, reports.size());
      assertFalse(check.enabled());
      assertTrue(packet.onGround());
      PacketEventBus.dispatch(new PacketReceiveEvent(user, packet));
      assertEquals(1, reports.size());
      assertTrue(packet.onGround());
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  private List<UUID> captureMovementReports(boolean resetDuringLookup) throws Exception {
    MinecraftVersion.setCurrent(new MinecraftVersion("1.8.8"));
    createUser(ProtocolVersions.VER_26_3);
    var plugin = IntavePlugin.singletonInstance();
    plugin.settings().set("check.movement.enabled", false);
    enableMovementReports("AGGRESSIVE");
    var service = new CheckService(plugin);
    field(IntavePlugin.class, "checkService").set(plugin, service);
    service.checks().add(check);
    var cachedMovement = service.searchCheck(Movement.class);
    assertFalse(service.setEnabled(cachedMovement, false));
    assertTrue(cachedMovement.enabled());
    assertTrue(cachedMovement.shouldProcessEvents());
    modules.register(new BukkitEventSubscriptionLinker(plugin));
    modules.register(modules.linker);
    modules.register(new NayoroEventSubscriptionLinker(plugin));
    var reports = modules.captureReports();
    var server = Bukkit.getServer();
    field(Bukkit.class, "server").set(null, Proxy.newProxyInstance(Server.class.getClassLoader(),
      new Class<?>[]{Server.class}, (proxy, method, args) -> {
        Object result = method.invoke(server, args);
        if (method.getName().equals("getPlayer")) {
          if (resetDuringLookup) {
            service.reset();
          }
          return user.player();
        }
        return result;
      }));
    return reports;
  }

  private void checkMovementDuringShutdown(boolean resetDuringLookup) throws Exception {
    var reports = captureMovementReports(resetDuringLookup);
    var service = IntavePlugin.singletonInstance().checks();
    var cachedMovement = service.searchCheck(Movement.class);
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      var movement = user.meta().movement();
      Position destination = new Position(4.5, 64, 4.5);
      movement.setVerifiedLastPosition(new Position(68.5, 64, 4.5), "before teleport");
      movement.applyTeleportMovement(PositionMoveRotation.withoutMotion(destination, Rotation.zero()), false);
      moveAtSpawn(destination);
      if (!resetDuringLookup) {
        service.reset();
      }
      movement.updateMovement(destination.add(new Motion(0, FIRST_FALL_Y, 0)), null);
      cachedMovement.receiveMovement(user, true, false);
      assertFalse(cachedMovement.enabled());
      assertFalse(cachedMovement.shouldProcessEvents());
      assertEquals(resetDuringLookup ? 1 : 0, reports.size());
      assertFalse(movement.movementCheckFailed);
      assertTrue(corrections.isEmpty());
      assertThrows(IllegalStateException.class, () -> service.searchCheck(Movement.class));
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  @Test
  void fallingAfterLandingOnAnUnconfirmedTeleportFloorStillReportsACollision() throws Exception {
    checkTeleportFloor(ClientChunkState.PENDING, 2, new Motion(0, FIRST_FALL_Y, 0), true);
  }

  private void checkTeleportFloor(ClientChunkState state, int fallTick, Motion motion, boolean expectReport) throws Exception {
    MinecraftVersion.setCurrent(new MinecraftVersion("1.8.8"));
    var reports = modules.captureReports();
    for (int protocol : new int[]{ProtocolVersions.VER_1_21_11, ProtocolVersions.VER_26_3}) {
      createUser(protocol);
      assertTeleportFall(state, fallTick, motion, expectReport, reports);
    }
  }

  private void assertTeleportFall(
    ClientChunkState state, int fallTick, Motion motion, boolean expectReport, List<UUID> reports
  ) throws Exception {
    enableMovementReports("AGGRESSIVE");
    corrections.clear();
    reports.clear();
    var movement = user.meta().movement();
    Position destination = new Position(4.5, 64, 4.5);
    movement.setVerifiedLastPosition(new Position(68.5, 64, 4.5), "before teleport");
    var connection = user.meta().connection();
    if (state == ClientChunkState.UNLOADED) {
      connection.unloadClientChunk(0, 0);
    } else if (state == ClientChunkState.PENDING) {
      connection.pendingClientChunkLoad(0, 0);
    }
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      movement.applyTeleportMovement(PositionMoveRotation.withoutMotion(destination, Rotation.zero()), false);
      for (int tick = 0; tick < fallTick; tick++) {
        moveAtSpawn(destination);
      }
      assertTrue(reports.isEmpty());
      assertTrue(corrections.isEmpty());
      moveAtSpawn(destination.add(motion));
      assertEquals(1, corrections.size());
      assertEquals(destination, corrections.getFirst().change().position());
      assertEquals(expectReport ? 1 : 0, reports.size());
      if (expectReport) {
        assertTrue(user.meta().violationLevel().physicsOffset > 0);
      } else {
        assertEquals(0, user.meta().violationLevel().physicsOffset);
      }
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  @Test
  void holdingForwardWithHighSlownessDoesNotLoopBetweenSpawnAndCorner() throws Exception {
    checkSlownessAtSpawn(false);
  }

  @Test
  void unearnedGroundMovementWithHighSlownessStillTriggersCorrections() throws Exception {
    checkSlownessAtSpawn(true);
  }

  private void checkSlownessAtSpawn(boolean extraGroundMotion) throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_4);
    createUser(ProtocolVersions.VER_26_4);
    enableMovementReports("AGGRESSIVE");
    var abilities = user.meta().abilities();
    var slowness = AttributeModifier.newBuilder(UUID.randomUUID())
      .withName("minecraft:effect.slowness").withOperation(AttributeModifier.Operation.ADD_PERCENTAGE)
      .withAmount((double) -0.15F * 256).build();
    abilities.updateAttribute(abilities.findAttribute(AttributeType.MOVEMENT_SPEED), 0.1D, List.of(slowness));
    var movement = user.meta().movement();
    Position center = new Position(4.5, 64, 4.5);
    movement.setWorldBorder(movement.border().withCenterAt(center).withSize(1));
    movement.setOnGround(true);
    movement.setLastOnGround(true);
    movement.input = new Input(true, false, false, false, false, false, false);
    var spawn = PositionMoveRotation.withoutMotion(center, new Rotation(45, 0));
    // The teleport clears velocity. The first step has zero ground speed and no downward
    // collision. On the next tick the client uses air control and lands on the floor.
    double airStep = (double) 0.98F * 0.02F * (float) Math.sqrt(0.5);
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      var reports = modules.captureReports();
      for (int i = 0; i < 12; i++) {
        movement.applyTeleportMovement(spawn, null);
        movement.setRotation(spawn.rotation());
        moveAtSpawn(extraGroundMotion ? center.add(0, 0, 0.16) : center);
        moveAtSpawn(movement.verifiedLastPosition().add(-airStep, 0, airStep));
      }
      if (extraGroundMotion) {
        assertFalse(reports.isEmpty());
        assertFalse(corrections.isEmpty());
      } else {
        assertTrue(corrections.isEmpty(), corrections::toString);
        assertTrue(reports.isEmpty());
        assertEquals(0, user.meta().violationLevel().physicsVL);
        assertEquals(0, user.meta().violationLevel().physicsOffset);
      }
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  private void moveAtSpawn(Position target) {
    var movement = user.meta().movement();
    movement.updateMovement(target, null);
    check.receiveMovement(user, true, false);
    boolean rejected = movement.invalidMovement;
    if (!rejected) {
      check.endMovement(user, true, false);
      movement.setLastOnGround(movement.onGround());
      movement.setVerifiedLastPosition(movement.position(), "accepted step");
      movement.recordTickMovement(true, false);
    }
    movement.finishMovementPacket();
    user.meta().completeClientTick();
    if (rejected) {
      var correction = corrections.getLast();
      movement.applyTeleportMovement(correction.change(), correction.onGround());
    }
  }

  private void prepareGroundJump(Position start) throws Exception {
    MinecraftVersion.setCurrent(new MinecraftVersion("1.8.8"));
    createUser(ProtocolVersions.VER_26_3);
    enableMovementReports("AGGRESSIVE");
    var movement = user.meta().movement();
    movement.setPosition(start);
    movement.setVerifiedPosition(start);
    movement.setVerifiedLastPosition(start, "standing on floor");
    movement.resetPositionReport();
    movement.setOnGround(true);
    movement.setLastOnGround(true);
    movement.setBaseMotion(0, FIRST_FALL_Y, 0);
  }

  @Test
  void towerPlacementBesideThePlayerCannotIncreaseJumpHeight() throws Exception {
    Position start = Position.of(4.71, 64, 4.5);
    prepareGroundJump(start);
    var movement = user.meta().movement();
    movement.input = JUMP;
    // The new block overlaps the edge of both boxes, with clear headroom.
    cache.setStone(5, 64, 4);
    movement.activeTick(MoveMetric.BLOCK_PLACEMENT);
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      var reports = modules.captureReports();
      movement.updateMovement(start.add(0, JUMP_Y + 0.5D, 0), null);
      check.receiveMovement(user, true, false);
      assertEquals(JUMP_Y, movement.simulationResult().offsetMotion().motionY(), 1.0E-6);
      assertEquals(List.of(user.id()), reports);
      assertEquals(1, corrections.size());
      assertTrue(movement.invalidMovement);
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  @Test
  void repeatedTowerJumpsCanLandOnEachNewBlock() throws Exception {
    prepareGroundJump(Position.of(4.5, 64, 4.5));
    var movement = user.meta().movement();
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      var reports = modules.captureReports();
      for (int floor = 64; floor < 67; floor++) {
        double velocity = JUMP_Y;
        double feet = floor;
        boolean placed = false;
        for (int tick = 0; tick < 10; tick++) {
          movement.input = tick == 0 ? JUMP : Input.none();
          if (!placed && feet >= floor + 1) {
            cache.setStone(4, floor, 4);
            movement.activeTick(MoveMetric.BLOCK_PLACEMENT);
            placed = true;
          }
          feet = Math.max(feet + velocity, placed ? floor + 1 : floor);
          moveAtSpawn(Position.of(4.5, feet, 4.5));
          assertEquals(0, user.meta().violationLevel().physicsOffset);
          assertEquals(0, user.meta().violationLevel().physicsVL);
          velocity = (velocity - 0.08D) * 0.98F;
        }
        assertEquals(floor + 1, movement.verifiedLastPositionY());
        assertTrue(movement.onGround());
      }
      assertTrue(reports.isEmpty());
      assertTrue(corrections.isEmpty());
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  private void crouchUnderCeiling(Position start) {
    cache.horizontalFill(66);
    var movement = user.meta().movement();
    movement.setSneaking(true);
    movement.input = Input.none().withKeysSetTo(0, 0, false, true, false);
    moveAtSpawn(start);
    assertEquals(Pose.CROUCHING, movement.pose());
    movement.input = Input.none().withKeysSetTo(0, 0, true, true, false);
  }

  @Test
  void crouchingCannotReachTheCeilingOnTheFirstJumpTick() throws Exception {
    Position start = Position.of(4.5, 64, 4.5);
    prepareGroundJump(start);
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      modules.captureReports();
      crouchUnderCeiling(start);
      moveAtSpawn(start.add(0, 0.5D, 0));
      assertTrue(user.meta().violationLevel().physicsOffset > 0);
      assertTrue(user.meta().violationLevel().physicsVL > 0);
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  @Test
  void releasingSneakDuringAJumpKeepsThePlayerCrouchedUntilTheyFit() throws Exception {
    Position start = Position.of(4.5, 64, 4.5);
    prepareGroundJump(start);
    var movement = user.meta().movement();
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      var reports = modules.captureReports();
      crouchUnderCeiling(start);
      moveAtSpawn(start.add(0, JUMP_Y, 0));
      movement.setSneaking(false);
      movement.input = Input.none();
      moveAtSpawn(start.add(0, 0.5D, 0));
      assertTrue(movement.collidedVertically());
      assertEquals(Pose.CROUCHING, movement.pose());

      double height = 0.5D;
      double velocity = FIRST_FALL_Y;
      while (height > 0) {
        height = Math.max(0, height + velocity);
        moveAtSpawn(start.add(0, height, 0));
        assertEquals(height > 2.0D - 1.8F ? Pose.CROUCHING : Pose.STANDING, movement.pose());
        velocity = (velocity - 0.08D) * 0.98F;
      }
      assertTrue(movement.onGround());
      assertEquals(0, user.meta().violationLevel().physicsOffset);
      assertEquals(0, user.meta().violationLevel().physicsVL);
      assertTrue(reports.isEmpty());
      assertTrue(corrections.isEmpty());
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  @Test
  void modernMainHandResetStillRunsWhenSlotSwitchPredictionIsExhausted() throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_4);
    createUser(ProtocolVersions.VER_1_21_4);
    enableMovementReports();
    var reports = modules.captureReports();
    var inventory = user.meta().inventory();
    setHotbarItem(user, 0, "bow");
    setHotbarItem(user, 1, "arrow");
    inventory.activateHand(PlayerHand.MAIN_HAND);
    for (int tick = 0; tick < 5; tick++) {
      inventory.tickComplete();
    }
    assertTrue(inventory.handActive());
    var movement = user.meta().movement();
    movement.handItemSimulationFails = 2;
    movement.setOnGround(true);
    movement.setLastOnGround(true);
    movement.input = new Input(true, false, false, false, false, false, false);
    movement.setBaseMotion(0, FIRST_FALL_Y, 0.1);
    user.meta().violationLevel().physicsVL = 100;
    user.meta().violationLevel().physicsOffset = 0.6;
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      movement.updateMovement(4, 64, 4.198, 0, 0, true, false);
      check.receiveMovement(user, true, false);
      assertTrue(movement.lastMovementConfiguration().isHandActive());
      assertFalse(reports.isEmpty(), messages::getLast);
      assertTrue(inventory.releaseItemNextTick);
      assertTrue(inventory.lastFoodConsumptionBlockRequest > 0);
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  @Test
  void offhandMealFillingHungerAllowsWalkingBeforeTheHealthUpdate() throws Exception {
    checkWalkingAfterOffhandMeal(17, false);
  }

  @Test
  void offhandMealLeavingHungerStillRequiresSlowdownOnTheNextUse() throws Exception {
    checkWalkingAfterOffhandMeal(13, true);
  }

  private void checkWalkingAfterOffhandMeal(int initialFood, boolean expectSlowdown) throws Exception {
    MinecraftVersion.setCurrent(new MinecraftVersion("26.4"));
    serverFoodLevel = initialFood;
    createUser(ProtocolVersions.VER_1_21_11);
    enableMovementReports();
    modules.linker.linkSubscriptionsIn(new PlayerHandTracker());
    var reports = modules.captureReports();
    var inventory = user.meta().inventory();
    setHotbarItem(user, 0, "netherite_sword");
    var carrots = new ItemStack(MinecraftKey.withDefaultNamespace("golden_carrot"), 6, user.protocolVersion());
    inventory.playerInventory().update(user.protocolVersion(), 0, false, Map.of(45, carrots), false, null).run();
    MutableUseItemPacket use = WirePackets.createPlayPacket(PacketType.Client.USE_ITEM, user.protocolVersion());
    use.setHand(PlayerHand.OFF_HAND);
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      PacketEventBus.dispatch(new PacketReceiveEvent(user, use));
      assertTrue(inventory.handActive());
      for (int tick = 0; tick < 32; tick++) {
        inventory.tickComplete();
      }

      // Paper sends status 9 before PlayerItemConsumeEvent. The 1.21.11 client retries
      // held use even when the previous carrot just filled the hunger bar.
      var finish = new EntityStatusWirePacket(user.entityId(), (byte) 9);
      var delivery = PacketEventBus.dispatch(new PacketSendEvent(user, finish));
      assertTrue(inventory.handActive());
      PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, delivery.getLast()));
      assertFalse(inventory.handActive());
      PacketEventBus.dispatch(new PacketReceiveEvent(user, use));

      var movement = user.meta().movement();
      movement.setOnGround(true);
      movement.setLastOnGround(true);
      movement.input = new Input(true, false, false, false, false, false, false);
      float drag = 0.6F * 0.91F;
      double previousStep = 0.98F * 0.2F * 0.1F / (1.0D - drag);
      double carry = previousStep * drag;
      movement.setBaseMotion(0, FIRST_FALL_Y, carry);
      double step = carry + 0.98F * 0.1F;
      movement.updateMovement(4, 64, 4 + step, 0, 0, true, false);
      check.receiveMovement(user, true, false);
      if (expectSlowdown) {
        assertTrue(inventory.handActive());
        assertEquals(0.0784, step - movement.simulationResult().offsetMotion().motionZ(), 1.0E-6);
        assertTrue(user.meta().violationLevel().physicsVL > 0);
      } else {
        assertTrue(reports.isEmpty(), messages::getLast);
        assertEquals(step, movement.simulationResult().offsetMotion().motionZ(), 1.0E-6);
        assertFalse(inventory.handActive());
        assertEquals(0, user.meta().violationLevel().physicsVL);
        assertEquals(0, user.meta().violationLevel().physicsOffset);
      }
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  @Test
  void walkingBackwardsWithAKnockbackSwordDoesNotTriggerAnAttackSlowdown() throws Exception {
    MinecraftVersion.setCurrent(new MinecraftVersion("26.4"));
    createUser(773);
    enableMovementReports();
    modules.linker.linkSubscriptionsIn(new AttackDispatcher());
    user.meta().connection().enterEntity(new Entity(42,
      new EntityTypeData("Player", HitboxSize.playerDefault(), 0, true, 11), true));
    setHotbarItem(user, 0, "netherite_sword", "knockback");
    var movement = user.meta().movement();
    movement.setOnGround(true);
    movement.setLastOnGround(true);
    movement.input = new Input(false, true, false, false, false, false, false);
    // On ordinary ground the client carries the previous step through friction,
    // then adds walking input. The enchantment is evaluated only on the server.
    double carry = -0.2 * (0.6F * 0.91F);
    double step = carry - 0.98F * 0.1F;
    movement.setBaseMotion(0, -0.08 * 0.98F, carry);
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      MutableEntityUsePacket attack = WirePackets.createPlayPacket(PacketType.Client.USE_ENTITY, 773);
      attack.setEntityId(42);
      attack.setAction(EntityUseAction.ATTACK);
      PacketEventBus.dispatch(new PacketReceiveEvent(user, attack));
      assertStepsAfterHit(step, -0.98F * 0.1F, false);
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  @Test
  void sprintHitWithSwordSelectedOnPreviousTickKeepsFullMotion() throws Exception {
    checkSwordSwitchHit(false);
  }

  @Test
  void sprintHitWithSwordSelectedDuringAttackTickReducesMotion() throws Exception {
    checkSwordSwitchHit(true);
  }

  private void checkSwordSwitchHit(boolean charged) throws Exception {
    MinecraftVersion.setCurrent(new MinecraftVersion("26.3"));
    createUser(777);
    enableMovementReports();
    modules.linker.linkSubscriptionsIn(new PlayerHandTracker());
    modules.linker.linkSubscriptionsIn(new AttackDispatcher());
    user.meta().connection().enterEntity(new Entity(42,
      new EntityTypeData("Player", HitboxSize.playerDefault(), 0, true, 11), true));
    setHotbarItem(user, 0, null);
    setHotbarItem(user, 1, "netherite_sword", "knockback");
    var movement = user.meta().movement();
    movement.setOnGround(true);
    movement.setLastOnGround(true);
    movement.setSprinting(true);
    movement.input = new Input(true, false, false, false, false, false, true);
    // The 26.3 client sprints from rest for four steps before pressing the sword key.
    double acceleration = (double) 0.98F * (float) (0.1F * (1.0D + 0.3F));
    double carry = 0;
    int steps = charged ? 4 : 5;
    for (int tick = 0; tick < steps; tick++) {
      carry = (carry + acceleration) * (0.6F * 0.91F);
    }
    movement.setBaseMotion(0, -0.08 * 0.98F, carry);
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      for (int tick = 0; tick < 1 + steps; tick++) {
        PacketEventBus.dispatch(new PacketReceiveEvent(user, new ClientTickEndWirePacket()));
      }
      // The slot packet precedes the attack in both cases. Only a key press on
      // the previous tick has already reset the client's attack strength.
      PacketEventBus.dispatch(new PacketReceiveEvent(user, new HeldItemSlotWirePacket(1)));
      PacketEventBus.dispatch(new PacketReceiveEvent(user, new AttackEntityWirePacket(42)));
      PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(PacketType.Client.PUNCH, 777)));
      double step = (charged ? carry * 0.6 : carry) + acceleration;
      assertStepsAfterHit(step, acceleration, charged);
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  private void assertStepsAfterHit(double step, double acceleration, boolean reduced) throws Exception {
    var reports = modules.captureReports();
    var movement = user.meta().movement();
    movement.updateMovement(4, 64, 4 + step, 0, 0, true, false);
    check.receiveMovement(user, true, false);
    assertTrue(reports.isEmpty(), messages::getLast);
    assertEquals(reduced, movement.ticks(MoveMetric.ATTACK_REDUCE_APPLIED) > 0);
    check.endMovement(user, true, false);
    movement.setVerifiedLastPosition(movement.position(), "previous move");
    movement.recordTickMovement(true, false);
    user.meta().completeClientTick();

    double nextStep = step * (0.6F * 0.91F) + acceleration;
    movement.updateMovement(4, 64, 4 + step + nextStep, 0, 0, true, false);
    check.receiveMovement(user, true, false);
    assertTrue(reports.isEmpty(), messages::getLast);
    assertEquals(0, user.meta().violationLevel().physicsVL);
    assertEquals(0, user.meta().violationLevel().physicsOffset);
  }

  @Test
  void missedAttackSlowdownOnGroundReportsAboveOffsetThreshold() throws Exception {
    enableMovementReports();
    var violations = user.meta().violationLevel();
    violations.physicsVL = 22.3;

    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      var reports = modules.captureReports();
      moveAfterAttack(true, 0.3, 0.215386);
      assertEquals(150, violations.physicsVL);
      assertEquals(8 * (3 * 0.035386) - 0.002, violations.physicsOffset, 1e-6);
      assertEquals(List.of(user.id()), reports);
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  @Test
  void invalidMoveWithSkippedReduceGainsNormalInternalVL() {
    moveAfterAttack(false, 0.1, 0.11);

    assertEquals(1, user.meta().violationLevel().physicsVL);
    assertEquals(0.029, user.meta().violationLevel().physicsOffset, 1e-6);
  }

  @Test
  void matchingReducedMotionGainsNoVL() {
    moveAfterAttack(true, 0.1, 0.06);

    assertEquals(0, user.meta().violationLevel().physicsVL);
    assertEquals(0, user.meta().violationLevel().physicsOffset);
  }

  @Test
  void nextMovementBeforeClientTickEndDoesNotInheritTheReduction() {
    moveAfterAttack(true, 0.1, 0.06);
    var movement = user.meta().movement();
    assertEquals(1, movement.ticks(MoveMetric.ATTACK_REDUCE_APPLIED));

    movement.setVerifiedLastPosition(movement.position(), "previous move");
    movement.setBaseMotion(0.1, 0, 0);
    movement.updateMovement(4.17, 64, 4, 0, 0, true, false);
    check.receiveMovement(user, true, false);

    assertEquals(1, user.meta().violationLevel().physicsVL);
    assertEquals(0.029, user.meta().violationLevel().physicsOffset, 1e-6);
  }

  private void moveAfterAttack(boolean mandatory, double baseX, double receivedX) {
    var movement = user.meta().movement();
    movement.setBaseMotion(baseX, 0, 0);
    movement.queueTickAmbiguousUpdate(Reduce.openEnded(true, mandatory, movement));
    movement.activeTick(MoveMetric.ATTACK_REDUCE);
    movement.updateMovement(4 + receivedX, 64, 4, 0, 0, true, false);
    check.receiveMovement(user, true, false);
  }

  @Test
  void cancelledSetbackStillReportsTheViolationAndDoesNotInvalidateMovement() throws Exception {
    enableMovementReports("AGGRESSIVE");
    validation = new MovementValidation(check, new DefaultSimulationEvaluator());
    var movement = user.meta().movement();
    movement.updateMovement(6, 64, 4, 0, 0, true, false);
    UserRepository.manuallyRegisterUser(user.player(), user);
    var requested = new ArrayList<CorrectionType>();
    try (var listener = new CorrectionListener(modules, event -> {
      requested.add(event.type());
      event.setCancelled(true);
    })) {
      var reports = modules.captureReports();
      assertTrue(validation.validate(user, search(0.1)));
      assertEquals(List.of(CorrectionType.MOVEMENT_SETBACK), requested);
      assertEquals(List.of(user.id()), reports);
      assertTrue(corrections.isEmpty());
      assertFalse(movement.invalidMovement);
      assertFalse(movement.inRecovery);
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  @Test
  void onlyWebCorrectionsReplaceTheSelectedTickWithAKeylessTick() throws Exception {
    enableMovementReports("AGGRESSIVE");
    validation = new MovementValidation(check, new DefaultSimulationEvaluator());
    var movement = user.meta().movement();
    movement.updateMovement(6, 64, 4, 0, 0, true, false);
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      modules.captureReports();
      movement.setInWeb(true);
      assertTrue(validation.validate(user, search(0.1)));
      assertEquals(4.0, corrections.getLast().change().position().getX());

      movement.setInWeb(false);
      assertTrue(validation.validate(user, search(0.1)));
      assertEquals(4.1, corrections.getLast().change().position().getX());
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  @Test
  void setbackUsesOnlyTheCurrentPacketDirectionsIncludingRelease() {
    var movement = user.meta().movement();
    movement.lastKeyForward = -1;
    movement.lastKeyStrafe = 1;
    movement.input = new Input(true, false, false, true, true, true, true);
    var selected = packetConfiguration().withSprinting().withJump().withActiveHand();

    assertEquals(MovementConfiguration.blank().withKeypress(1, -1), predictSetback(selected, true));
    assertEquals(MovementConfiguration.blank(), predictSetback(selected, false));
    movement.input = Input.none();
    assertEquals(MovementConfiguration.blank(), predictSetback(packetConfiguration(), true));
  }

  @Test
  void invalidPacketKeysNeverFallBackToPreviousKeys() {
    var movement = user.meta().movement();
    movement.lastKeyForward = 1;
    movement.input = new Input(false, true, true, false, false, false, false);

    var selected = packetConfiguration();
    assertEquals(MovementConfiguration.blank(), predictSetback(selected.withSprinting(), true));
    user.meta().inventory().updateInventoryOpenState(true);
    assertEquals(MovementConfiguration.blank(), predictSetback(selected.withoutSprinting(), true));
  }

  @Test
  void setbackValidatesRememberedKeysWhenPacketsAreUnavailable() {
    user.meta().protocol().setInputPacketsAvailable(false);
    var movement = user.meta().movement();
    movement.input = new Input(true, false, false, false, false, false, false);
    movement.lastKeyStrafe = 1;

    assertEquals(MovementConfiguration.blank().withKeypress(0, 1), predictSetback(MovementConfiguration.blank(), true));
    assertEquals(MovementConfiguration.blank(), predictSetback(MovementConfiguration.blank().withSprinting(), true));
    movement.lastKeyStrafe = 2;
    assertEquals(MovementConfiguration.blank(), predictSetback(MovementConfiguration.blank(), true));
  }

  @Test
  void setbackUsesPaddlesAndLegacySteeringForVehicles() {
    var movement = user.meta().movement();
    movement.setSimulator(Simulators.BOAT);
    movement.input = new Input(false, true, false, false, false, false, false);
    movement.boatInput = new Input(true, false, false, false, false, false, false);
    assertEquals(MovementConfiguration.blank().withKeypress(1, 0), predictSetback(packetConfiguration(), true));

    user.meta().protocol().setInputPacketsAvailable(false);
    movement.legacyVehicleKeyInput = true;
    movement.legacyVehicleStrafeKey = -1;
    assertEquals(MovementConfiguration.blank().withKeypress(0, -1), predictSetback(packetConfiguration(), true));
  }

  private MovementConfiguration packetConfiguration() {
    var movement = user.meta().movement();
    var input = MovementSearchInput.forTick(user, movement.simulator(), movement, false);
    var searcher = new Searcher<>(MovementSearchBranchers.tick(), MovementSearchBranch::blank);
    return searcher.searchConfigurationsFor(input).iterator().next().moveConfig();
  }

  private MovementConfiguration predictSetback(MovementConfiguration selected, boolean withPressedKeys) {
    var validator = new MovementValidation(check, new DefaultSimulationEvaluator()).new Validator(user);
    var result = SimulationResult.untouched(Motion.newEmpty());
    validator.simulation = Simulation.of(user, selected, user.meta().movement().immutableView(), result).reusableCopy();
    return validator.simulateSetbackTick(withPressedKeys).configuration();
  }

  @Test
  void matchingMoveDoesNotInheritVelocityOrTags() {
    validation = new MovementValidation(check, (u, env, px, py, pz, mx, my, mz, ladder, entity, tags) -> {
      tags.add(EvaluationTag.SLIME);
      return px == mx ? 0 : 0.3;
    });
    var movement = user.meta().movement();
    movement.updateMovement(4.13, 64, 4, 0, 0, true, false);
    movement.setPast(MoveMetric.EXTERNAL_VELOCITY, 0);
    assertFalse(validation.validate(user, search(0.05)));
    assertTrue(messages.getFirst().contains(" vlt:0"));
    assertTrue(messages.getFirst().contains("HSLIME"));

    movement.updateMovement(4.25, 64, 4, 0, 0, true, false);
    assertFalse(validation.validate(user, search(0.25)));
    assertEquals(2, messages.size());
    assertFalse(messages.getLast().contains(" vlt:"));
    assertFalse(messages.getLast().contains("SLIME"));
    assertEquals(4.25, movement.verifiedPosition().getX());
    assertEquals(1, check.baseStatistics().totalPasses());
    assertEquals(2, check.baseStatistics().totalProcessed());
  }

  @Test
  void nestedValidationPreservesTheOuterSimulation() {
    var nested = new AtomicBoolean();
    validation = new MovementValidation(check, (u, env, px, py, pz, mx, my, mz, ladder, entity, tags) -> {
      if (nested.compareAndSet(false, true)) {
        tags.add(EvaluationTag.LADDER);
        assertFalse(validation.validate(user, search(0)));
      }
      return 0;
    });
    assertFalse(validation.validate(user, search(0.01)));
    assertEquals(2, messages.size());
    assertFalse(messages.getFirst().contains("LADDER"));
    assertTrue(messages.getLast().contains("VLADDER"));
    assertEquals(2, check.baseStatistics().totalPasses());
  }

  @Test
  void failedEvaluationLeavesTheNextMoveClean() {
    var fail = new AtomicBoolean(true);
    var failure = new IllegalStateException("failed to evaluate");
    validation = new MovementValidation(check, (u, env, px, py, pz, mx, my, mz, ladder, entity, tags) -> {
      assertTrue(tags.isEmpty());
      if (fail.getAndSet(false)) {
        tags.add(EvaluationTag.WEB);
        throw failure;
      }
      return 0;
    });

    assertSame(failure, assertThrows(IllegalStateException.class, () -> validation.validate(user, search(0.01))));
    assertFalse(validation.validate(user, search(0.02)));
    assertEquals(1, messages.size());
    assertFalse(messages.getFirst().contains("WEB"));
    assertEquals(1, check.baseStatistics().totalPasses());
  }

  @Test
  void serverLaunchedBoatKeepsItsVelocityThroughTheNextTick() throws Exception {
    startBoatRide(ProtocolVersions.VER_1_21_11);
    sendMotion(velocityFor(user.meta().movement().vehicle().entityId()));
    checkBoatLaunch(2);
  }

  @Test
  void riderVelocityDoesNotLaunchTheBoat() throws Exception {
    startBoatRide(ProtocolVersions.VER_1_21_11);
    sendMotion(velocityFor(user.entityId()));
    checkBoatLaunch(0);
  }

  @Test
  void boatVelocityRequiresDriverControlWhenAcknowledged() throws Exception {
    startBoatRide(ProtocolVersions.VER_1_21_11);
    var movement = user.meta().movement();
    int boatId = movement.vehicle().entityId();
    var event = new PacketSendEvent(user, velocityFor(boatId));
    PacketEventBus.dispatch(event);
    assertTrue(movement.allTickAmbiguousUpdates().isEmpty());
    user.meta().connection().noteMount(11, boatId);
    user.meta().connection().noteMount(user.entityId(), boatId);
    acknowledgeMotion(event);
    assertTrue(movement.allTickAmbiguousUpdates().isEmpty());
  }

  @Test
  void boatImpulseAddsToExistingVelocity() throws Exception {
    startBoatRide(ProtocolVersions.VER_26_4);
    var movement = user.meta().movement();
    movement.setBaseMotion(0, 0.25, 0);
    sendMotion(new AddEntityMotionWirePacket(movement.vehicle().entityId(), new Motion(0, 1, 0)));
    checkBoatLaunch(1.25);
  }

  @Test
  void unrequestedBoatLaunchStillTriggersACorrection() throws Exception {
    startBoatRide(ProtocolVersions.VER_1_21_11);
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      var reports = modules.captureReports();
      moveAtSpawn(new Position(4, 65.96, 4));
      assertEquals(1, reports.size());
      assertEquals(1, corrections.size());
      assertEquals(64, corrections.getFirst().change().position().getY());
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  private void startBoatRide(int protocol) throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_4);
    createUser(protocol);
    enableMovementReports("AGGRESSIVE");
    modules.linker.linkSubscriptionsIn(new MovementDispatcher());
    var type = new EntityTypeData("oak_boat", HitboxSize.of(1.375F, 0.5625F), 1, false, 0);
    var boat = Entity.create(42, type, false, protocol);
    user.meta().connection().enterEntity(boat);
    user.meta().connection().noteMount(user.entityId(), boat.entityId());
    var movement = user.meta().movement();
    movement.restoreRecordedVehicle(boat);
    movement.setOnGround(true);
    movement.setLastOnGround(true);
    movement.recordRiderPosition(Rotation.zero());
  }

  private MutableEntityVelocityPacket velocityFor(int entityId) {
    MutableEntityVelocityPacket packet = WirePackets.createPlayPacket(PacketType.Server.ENTITY_VELOCITY, user.protocolVersion());
    packet.setEntityId(entityId);
    packet.setMotion(new Motion(0, 2, 0));
    return packet;
  }

  private void sendMotion(Packet packet) {
    var event = new PacketSendEvent(user, packet);
    PacketEventBus.dispatch(event);
    acknowledgeMotion(event);
  }

  private void acknowledgeMotion(PacketSendEvent event) {
    for (Packet before : event.sendBefore()) {
      PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, before));
    }
    for (Packet after : event.sendAfter()) {
      PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, after));
    }
  }

  private void checkBoatLaunch(double velocity) throws Exception {
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      var reports = modules.captureReports();
      // AbstractBoat.floatBoat applies gravity before the first move and every airborne tick.
      double height = 64;
      for (int tick = 0; tick < 3; tick++) {
        velocity = Math.max(64 - height, velocity - 0.04D);
        height += velocity;
        moveAtSpawn(new Position(4, height, 4));
        assertTrue(reports.isEmpty(), "Unexpected report on tick " + tick);
        assertTrue(corrections.isEmpty(), corrections::toString);
        assertEquals(0, user.meta().violationLevel().physicsOffset);
      }
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  private HorseEntity rideHorse(int protocol) throws Exception {
    return assertInstanceOf(HorseEntity.class, ride(protocol, "Horse", HitboxSize.of(1.3964844F, 1.6F)));
  }

  private Entity ride(int protocol, String name, HitboxSize size) throws Exception {
    createUser(protocol);
    enableMovementReports();
    validation = new MovementValidation(check, new DefaultSimulationEvaluator());
    var type = new EntityTypeData(name, size, 1, true, 0);
    var entity = Entity.create(42, type, false, protocol);
    user.meta().connection().noteMount(user.entityId(), entity.entityId());
    var movement = user.meta().movement();
    movement.restoreRecordedVehicle(entity);
    assertSame(Simulators.MOUNT, movement.simulator());
    movement.updateMovement(6, 64, 4, 0, 0, true, false);
    movement.recordRiderPosition(Rotation.zero());
    return entity;
  }

  private void settleMount(Mountable mount) {
    mount.setSaddled(true);
    int ticks = mount instanceof StriderEntity ? 5 : 3;
    for (int tick = 0; tick < ticks; tick++) {
      mount.finishMove(true, true);
    }
  }

  @RepeatedTest(ProtocolVersions.VER_26_4_1 - ProtocolVersions.VER_1_21_2 + 1)
  void confirmedHorseDriverUsesNormalPhysicsValidation(RepetitionInfo repetition) throws Exception {
    int protocol = ProtocolVersions.VER_1_21_2 + repetition.getCurrentRepetition() - 1;
    HorseEntity horse = rideHorse(protocol);
    settleMount(horse);
    assertDriverValidation(protocol);
  }

  @RepeatedTest(5)
  void newAnimalDriversRequireConfirmedControlAndUseNormalValidation(RepetitionInfo repetition) throws Exception {
    int index = repetition.getCurrentRepetition() - 1;
    String[] names = {"Camel", "camel_husk", "happy_ghast", "Nautilus", "zombie_nautilus"};
    HitboxSize size = index < 2 ? HitboxSize.of(1.7F, 2.375F)
      : index == 2 ? HitboxSize.of(4.0F, 4.0F) : HitboxSize.of(0.875F, 0.95F);
    Mountable mount = assertInstanceOf(Mountable.class, ride(ProtocolVersions.VER_26_3, names[index], size));
    if (mount instanceof CamelEntity) {
      ((CamelEntity) mount).setGameTime(1000L);
    }
    assertFalse(user.meta().movement().canValidateMount());
    mount.setSaddled(true);
    mount.finishMove(true, true);
    mount.finishMove(true, true);
    assertFalse(user.meta().movement().canValidateMount());
    mount.finishMove(true, true);
    assertDriverValidation(ProtocolVersions.VER_26_3);
  }

  private void assertDriverValidation(int protocol) throws Exception {
    assertTrue(user.meta().movement().canValidateMount(), "Protocol " + protocol);
    UserRepository.manuallyRegisterUser(user.player(), user);
    try {
      modules.captureReports();
      assertFalse(validation.validate(user, search(2.0)));
      assertEquals(0.0, user.meta().violationLevel().physicsVL);
      assertTrue(validation.validate(user, search(0.1)));
      assertTrue(user.meta().violationLevel().physicsVL > 0);
      // The normal validator overrides SILENT above 1.5 blocks.
      assertEquals(1, corrections.size());
      assertEquals(4.1, corrections.getFirst().change().position().getX(), 1.0E-6);
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  private ItemSteeredEntity rideWithStick(int protocol, boolean pig) throws Exception {
    var animal = ride(protocol, pig ? "Pig" : "Strider", HitboxSize.of(0.9F, pig ? 0.9F : 1.7F));
    var mount = assertInstanceOf(ItemSteeredEntity.class, animal);
    var key = MinecraftKey.withDefaultNamespace(pig ? "carrot_on_a_stick" : "warped_fungus_on_a_stick");
    user.meta().inventory().playerInventory().updateHandEquipment(PlayerHand.MAIN_HAND, new ItemStack(key, 1, protocol)).getAsBoolean();
    settleMount(mount);
    return mount;
  }

  @RepeatedTest(2 * (ProtocolVersions.VER_26_4_1 - ProtocolVersions.VER_1_21_2 + 1))
  void itemSteeringRequiresStableControlBeforeCorrections(RepetitionInfo repetition) throws Exception {
    int index = repetition.getCurrentRepetition() - 1;
    int protocol = ProtocolVersions.VER_1_21_2 + index / 2;
    var mount = rideWithStick(protocol, index % 2 == 0);
    user.meta().movement().gliding = true;
    assertFalse(validation.validate(user, search(0.1)));
    user.meta().movement().gliding = false;
    mount.beginTeleport();
    assertFalse(validation.validate(user, search(0.1)));
    mount.confirmTeleport();
    assertFalse(validation.validate(user, search(0.1)));
    settleMount(mount);
    assertEquals(0.0, user.meta().violationLevel().physicsVL);
    assertDriverValidation(protocol);
  }

  @RepeatedTest(2 * (ProtocolVersions.VER_26_4_1 - ProtocolVersions.VER_1_21_2 + 1))
  void itemSteeringMovesForwardRegardlessOfRiderKeys(RepetitionInfo repetition) throws Exception {
    int index = repetition.getCurrentRepetition() - 1;
    int protocol = ProtocolVersions.VER_1_21_2 + index / 2;
    boolean pig = index % 2 == 0;
    rideWithStick(protocol, pig);
    var movement = user.meta().movement();
    movement.setOnGround(true);
    movement.setLastOnGround(true);
    movement.input = Input.none().withKeysSetTo(-1, 1, true, false, false);
    movement.completeClientTick();
    double forward = pig ? 0.05625 : 0.040425;
    movement.updateMovement(4, 64, 4 + forward, 0, 0, true, false);
    movement.recordRiderPosition(Rotation.zero());
    assertTrue(movement.canValidateMount());
    check.receiveMovement(user, true, false);
    assertEquals(0.0, movement.simulationResult().offsetMotion().distance(new Motion(0, 0, forward)), 1.0E-6);
    assertEquals(0.0, user.meta().violationLevel().physicsVL);
    assertTrue(corrections.isEmpty());
  }

  @Test
  void striderReplacesOnlyItsOwnColdModifierWithoutChangingOtherBranches() throws Exception {
    var strider = assertInstanceOf(StriderEntity.class, rideWithStick(ProtocolVersions.VER_26_3, false));
    var movement = user.meta().movement();
    var attributes = strider.attributes();
    for (String name : List.of("suffocating", "custom_slowdown")) {
      var modifier = AttributeModifier.newBuilder(null).withName(name).withKey(MinecraftKey.withDefaultNamespace(name))
        .withOperation(AttributeModifier.Operation.MULTIPLY_PERCENTAGE).withAmount(-0.34F).build();
      attributes.setModifierEnabled(AttributeType.MOVEMENT_SPEED, modifier, true);
    }
    var cold = movement.mutableView();
    cold.setCollideMaterial(Material.STONE);
    var warm = movement.mutableView();
    warm.setCollideMaterial(Material.LAVA);
    double tracked = attributes.movementSpeed();
    assertEquals(0.175 * 0.32 * 0.35, strider.riddenSpeed(user, cold), 1.0E-7);
    assertEquals(0.175 * 0.66 * 0.55, strider.riddenSpeed(user, warm), 1.0E-7);
    assertEquals(0.175 * 0.32 * 0.35, strider.riddenSpeed(user, cold), 1.0E-7);
    assertEquals(tracked, attributes.movementSpeed());
    warm.setInLava(true);
    strider.rememberFluidContact(user, warm);
    assertEquals(0.175 * 0.66 * 0.55, strider.riddenSpeed(user, cold), 1.0E-7);
    var state = strider.recordedState();
    strider.rememberFluidContact(user, cold);
    assertEquals(0.175 * 0.32 * 0.35, strider.riddenSpeed(user, cold), 1.0E-7);
    strider.restoreRecordedState(state, false);
    assertEquals(0.175 * 0.66 * 0.55, strider.riddenSpeed(user, cold), 1.0E-7);
  }

  @RepeatedTest(ProtocolVersions.VER_26_4_1 - ProtocolVersions.VER_1_21_2 + 1)
  void interpolatingPigKeepsTravelVelocityAndReportsDestination(RepetitionInfo repetition) throws Exception {
    int protocol = ProtocolVersions.VER_1_21_2 + repetition.getCurrentRepetition() - 1;
    var mount = rideWithStick(protocol, true);
    var movement = user.meta().movement();
    var start = new Position(4, 64, 4);
    var target = new Position(7, 64, 4);
    movement.setVerifiedLastPosition(start, "Before teleport");
    var heading = new Rotation(90, 0);
    movement.beginMountTeleport(PositionMoveRotation.withoutMotion(target, heading), true);
    movement.updateMovement(7, 64, 4, 0, 0, true, false);
    movement.recordRiderPosition(heading);
    assertTrue(mount.hasStableControl());
    assertFalse(movement.canValidateMount());
    check.receiveMovement(user, true, false);
    assertEquals(Motion.newEmpty(), movement.simulationResult().offsetMotion());
    // Older clients report the animal's heading. Later ones report the interpolation target.
    boolean reportsHeading = protocol < ProtocolVersions.VER_1_21_5;
    double travelX = reportsHeading ? -0.05625 : 0.0;
    double travelZ = reportsHeading ? 0.0 : 0.05625;
    assertEquals(travelX, movement.simulationResult().travelOffset().motionX(), 1.0E-6);
    assertEquals(travelZ, movement.simulationResult().travelOffset().motionZ(), 1.0E-6);
    check.endMovement(user, true, false);
    var path = movement.mountInterpolation();
    assertNotNull(path);
    assertEquals(5.0 + travelX, path.position().getX(), 1.0E-6);
    assertEquals(4.0 + travelZ, path.position().getZ(), 1.0E-6);
    assertEquals(target, movement.verifiedLastPosition());
    assertEquals(target, movement.position());
    assertEquals(travelX * 0.546, movement.mutableBaseMotionCopy().motionX(), 1.0E-6);
    assertEquals(travelZ * 0.546, movement.mutableBaseMotionCopy().motionZ(), 1.0E-6);
    assertTrue(corrections.isEmpty());
    assertEquals(0.0, user.meta().violationLevel().physicsVL);
  }

  @Test
  void missingStickAndLegacySessionsRemainPredictionOnly() throws Exception {
    for (boolean pig : List.of(true, false)) {
      rideWithStick(ProtocolVersions.VER_1_21, pig);
      assertFalse(validation.validate(user, search(0.1)));
      rideWithStick(ProtocolVersions.VER_26_3, pig);
      user.meta().inventory().playerInventory().updateHandEquipment(PlayerHand.MAIN_HAND, null).getAsBoolean();
      assertFalse(user.meta().movement().canValidateMount());
      assertFalse(validation.validate(user, search(0.1)));
      assertEquals(0.0, user.meta().violationLevel().physicsVL);
      assertEquals(0.0, user.meta().violationLevel().physicsOffset);
      assertTrue(corrections.isEmpty());
    }
  }

  @RepeatedTest(ProtocolVersions.VER_26_4_1 - ProtocolVersions.VER_1_21_2 + 1)
  void horseUsesPreviousTickDiagonalInputForChargedJump(RepetitionInfo repetition) throws Exception {
    int protocol = ProtocolVersions.VER_1_21_2 + repetition.getCurrentRepetition() - 1;
    HorseEntity horse = rideHorse(protocol);
    settleMount(horse);
    var movement = user.meta().movement();
    movement.setOnGround(true);
    movement.setLastOnGround(true);
    movement.input = Input.none().withKeysSetTo(1, 1, false, false, false);
    horse.onRiderJump(90, false);
    horse.finishMove(true, true);
    movement.completeClientTick();
    movement.input = Input.none();

    // Before 1.21.5 the horse normalized the diagonal after halving strafe.
    double forward = protocol < ProtocolVersions.VER_1_21_5 ? 2 / Math.sqrt(5) : 1 / Math.sqrt(2);
    Motion expected = new Motion(0.225 * forward / 2, 0.7, 0.4 + 0.225 * forward);
    movement.updateMovement(4 + expected.motionX, 64 + expected.motionY, 4 + expected.motionZ, 0, 0, true, false);
    movement.recordRiderPosition(Rotation.zero());
    assertTrue(movement.canValidateMount());
    check.receiveMovement(user, true, false);
    assertEquals(0.0, movement.simulationResult().offsetMotion().distance(expected), 1.0E-6, "Protocol " + protocol);
    assertEquals(0.0, user.meta().violationLevel().physicsVL);
    assertTrue(corrections.isEmpty());
  }

  @RepeatedTest(ProtocolVersions.VER_26_4_1 - ProtocolVersions.VER_1_21_2 + 1)
  void noHorseViolationsWithoutControlOrDuringTransitions(RepetitionInfo repetition) throws Exception {
    int protocol = ProtocolVersions.VER_1_21_2 + repetition.getCurrentRepetition() - 1;
    HorseEntity horse = rideHorse(protocol);
    var movement = user.meta().movement();
    assertFalse(validation.validate(user, search(0.1)));
    horse.setSaddled(true);
    assertFalse(validation.validate(user, search(0.1)));
    settleMount(horse);
    assertTrue(movement.canValidateMount());
    horse.beginTeleport();
    assertFalse(validation.validate(user, search(0.1)));
    horse.confirmTeleport();
    assertFalse(validation.validate(user, search(0.1)));
    settleMount(horse);
    movement.shulkerXToleranceRemaining = 1;
    assertFalse(validation.validate(user, search(0.1)));
    movement.shulkerXToleranceRemaining = 0;
    var connection = user.meta().connection();
    connection.unloadClientChunk(0, 0);
    assertFalse(validation.validate(user, search(0.1)));
    connection.pendingClientChunkLoad(0, 0).run();
    movement.recordRiderPosition(null);
    assertFalse(validation.validate(user, search(0.1)));
    movement.recordRiderPosition(Rotation.zero());
    assertTrue(movement.canValidateMount());
    connection.noteMount(99, 42);
    connection.noteMount(user.entityId(), 42);
    assertFalse(movement.controlsMount());
    assertFalse(validation.validate(user, search(0.1)));
    assertEquals(0.0, user.meta().violationLevel().physicsVL);
    assertEquals(0.0, user.meta().violationLevel().physicsOffset);
    assertTrue(corrections.isEmpty());
  }

  @Test
  void horseValidationRequiresKnownTickOrderAndFullKeyInput() throws Exception {
    for (int protocol : new int[]{ProtocolVersions.VER_1_16_4, ProtocolVersions.VER_1_21, ProtocolVersions.VER_26_4_1 + 1}) {
      settleMount(rideHorse(protocol));
      assertFalse(user.meta().movement().canValidateMount(), "Protocol " + protocol);
      assertFalse(validation.validate(user, search(0.1)));
      assertEquals(0.0, user.meta().violationLevel().physicsVL);
    }
    HorseEntity horse = rideHorse(ProtocolVersions.VER_1_21_2);
    user.meta().protocol().setInputPacketsAvailable(false);
    settleMount(horse);
    assertFalse(user.meta().movement().canValidateMount());
    assertFalse(validation.validate(user, search(0.1)));
    assertEquals(0.0, user.meta().violationLevel().physicsVL);
    user.meta().protocol().setInputPacketsAvailable(true);
    assertTrue(user.meta().movement().canValidateMount());
    user.meta().movement().steerMount(0.0F, 0.98F);
    assertFalse(user.meta().movement().canValidateMount());
    assertTrue(corrections.isEmpty());
  }

  @Test
  void sneakSpamDoesNotGrantHorizontalSpeedTolerance() {
    var evaluator = new DefaultSimulationEvaluator();
    for (int protocol : new int[]{ProtocolVersions.VER_1_8, ProtocolVersions.VER_1_21_4}) {
      createUser(protocol);
      var movement = user.meta().movement();
      movement.setSprinting(true);
      movement.setOnGround(true);
      movement.setLastOnGround(true);

      // Flat ground sneak-start tick: +0.05 overspeed must violate without SNEAKING tag.
      movement.setSneaking(true);
      movement.lastSneaking = false;
      movement.setVerifiedLastPosition(Position.of(4.0, 64.0, 4.0), "test");
      movement.setPosition(Position.of(4.33, 64.0, 4.0));
      var tags = java.util.EnumSet.noneOf(EvaluationTag.class);
      double groundStartVl = evaluator.calculateHorizontalViolationIncrease(
        user, movement, 0.28, 0.0, 0.33, 0.0, false, false, tags
      );
      assertTrue(groundStartVl > 0, "Expected ground sneak-start overspeed violation for protocol " + protocol);
      assertFalse(tags.contains(EvaluationTag.SNEAKING), "Unexpected SNEAKING tag for protocol " + protocol);

      // Flat ground sneak-release tick: +0.05 overspeed must violate without SNEAKING tag.
      movement.setSneaking(false);
      movement.lastSneaking = true;
      tags.clear();
      double groundReleaseVl = evaluator.calculateHorizontalViolationIncrease(
        user, movement, 0.28, 0.0, 0.33, 0.0, false, false, tags
      );
      assertTrue(groundReleaseVl > 0, "Expected ground sneak-release overspeed violation for protocol " + protocol);
      assertFalse(tags.contains(EvaluationTag.SNEAKING), "Unexpected SNEAKING tag for protocol " + protocol);

      // Mid-air sneak-spam tick: +0.03 overspeed must violate without SNEAKING tag.
      movement.setOnGround(false);
      movement.setLastOnGround(false);
      movement.setSneaking(true);
      movement.lastSneaking = false;
      movement.setPosition(Position.of(4.38, 64.3, 4.0));
      tags.clear();
      double airVl = evaluator.calculateHorizontalViolationIncrease(
        user, movement, 0.35, 0.0, 0.38, 0.0, false, false, tags
      );
      assertTrue(airVl > 0, "Expected mid-air sneak-spam overspeed violation for protocol " + protocol);
      assertFalse(tags.contains(EvaluationTag.SNEAKING), "Unexpected SNEAKING tag for protocol " + protocol);
    }
  }

  @Test
  void slowSneakAndActiveEdgeSneakRetainHorizontalTolerance() {
    var evaluator = new DefaultSimulationEvaluator();
    createUser(ProtocolVersions.VER_1_21_4);
    var movement = user.meta().movement();
    movement.setOnGround(true);
    movement.setLastOnGround(true);
    movement.setSneaking(true);
    movement.lastSneaking = false;

    // Legitimate slow sneaking on ground (< 0.08 per axis).
    movement.setVerifiedLastPosition(Position.of(4.0, 64.0, 4.0), "test");
    movement.setPosition(Position.of(4.05, 64.0, 4.0));
    var tags = java.util.EnumSet.noneOf(EvaluationTag.class);
    double slowVl = evaluator.calculateHorizontalViolationIncrease(
      user, movement, 0.02, 0.0, 0.05, 0.0, false, false, tags
    );
    assertEquals(0.0, slowVl);
    assertTrue(tags.contains(EvaluationTag.SNEAKING));

    // The client may have retained the motion that the simulated edge clipped.
    movement.setSprinting(true);
    movement.activeTick(MoveMetric.EDGE_SNEAKING);
    movement.setSimulationResult(new SimulationResult(
      new Motion(0.18, 0, 0), new Motion(0.08, 0, 0), null,
      true, false, false, false, false, false, true, 0
    ));
    movement.setPosition(Position.of(4.18, 64.0, 4.0));
    tags.clear();
    double edgeVl = evaluator.calculateHorizontalViolationIncrease(
      user, movement, 0.08, 0.0, 0.18, 0.0, false, false, tags
    );
    assertEquals(0.0, edgeVl);
    assertTrue(tags.contains(EvaluationTag.SNEAKING));
  }

  @Test
  void diagonalEdgeAllowanceUsesTheSimulatedSprintState() {
    createUser(ProtocolVersions.VER_26_3);
    var movement = user.meta().movement();
    movement.setOnGround(true);
    movement.setSneaking(true);
    movement.setSprinting(true);
    movement.activeTick(MoveMetric.EDGE_SNEAKING);
    movement.setVerifiedLastPosition(Position.of(4, 64, 4), "diagonal edge");
    movement.setPosition(Position.of(4.18, 64, 4.18));
    movement.setSimulationResult(new SimulationResult(
      new Motion(0.18, 0, 0.18), new Motion(0.08, 0, 0.08), null,
      true, false, true, false, false, false, true, 0
    ));
    var evaluator = new DefaultSimulationEvaluator();
    var tags = java.util.EnumSet.noneOf(EvaluationTag.class);
    movement.setLastMovementConfiguration(MovementConfiguration.blank());
    assertTrue(evaluator.calculateHorizontalViolationIncrease(
      user, movement, 0.08, 0.08, 0.18, 0.18, false, false, tags
    ) > 0);
    movement.setLastMovementConfiguration(MovementConfiguration.blank().withSprinting());
    assertEquals(0, evaluator.calculateHorizontalViolationIncrease(
      user, movement, 0.08, 0.08, 0.18, 0.18, false, false, tags
    ));
  }

  @Test
  void edgeSneakingCannotAddSpeedOnEitherAxisOrOnRelease() {
    var evaluator = new DefaultSimulationEvaluator();
    for (int protocol : new int[]{ProtocolVersions.VER_1_8, ProtocolVersions.VER_1_21_4, ProtocolVersions.VER_26_3}) {
      createUser(protocol);
      var movement = user.meta().movement();
      movement.setOnGround(true);
      movement.setLastOnGround(true);
      movement.setSprinting(true);
      movement.setSneaking(true);
      movement.activeTick(MoveMetric.EDGE_SNEAKING);
      movement.setVerifiedLastPosition(Position.of(4, 64, 4), "edge");
      Motion unclipped = new Motion(-0.28, 0, 0.05);
      Motion clipped = new Motion(-0.28, 0, 0);
      movement.setSimulationResult(new SimulationResult(
        unclipped, clipped, clipped, true, false, true, false, false, false, true, 0
      ));
      var tags = java.util.EnumSet.noneOf(EvaluationTag.class);
      for (double[] sent : new double[][]{{-0.395, 0}, {-0.28, 0.10}, {-0.28, -0.05}}) {
        movement.setPosition(Position.of(4 + sent[0], 64, 4 + sent[1]));
        tags.clear();
        assertTrue(evaluator.calculateHorizontalViolationIncrease(
          user, movement, -0.28, 0, sent[0], sent[1], false, false, tags
        ) > 0, "edge overspeed on " + protocol);
      }

      movement.setSneaking(false);
      movement.lastSneaking = true;
      movement.inactiveTick(MoveMetric.EDGE_SNEAKING);
      movement.setSimulationResult(SimulationResult.untouched(clipped));
      movement.setPosition(Position.of(3.605, 64, 4));
      tags.clear();
      assertTrue(evaluator.calculateHorizontalViolationIncrease(
        user, movement, -0.28, 0, -0.395, 0, false, false, tags
      ) > 0, "release overspeed on " + protocol);
      assertFalse(tags.contains(EvaluationTag.SNEAKING));
    }
  }

  private TickSearch search(double predictedX) {
    var result = SimulationResult.untouched(new Motion(predictedX, 0, 0));
    var simulation = Simulation.of(user, MovementConfiguration.blank(), user.meta().movement().mutableView(), result);
    return new TickSearch(simulation.reusableCopy(), 1, 1);
  }

  private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
    Field field = owner.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }
}

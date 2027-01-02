/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.module.tracker.entity;

import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.movement.Movement;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.packet.contract.immutable.EntityEquipmentPacket;
import de.jpx3.intave.packet.contract.immutable.EntityVelocityPacket;
import de.jpx3.intave.packet.wire.WirePacketTestSupport;
import de.jpx3.intave.packet.wire.payload.EntityEquipmentWirePacket;
import de.jpx3.intave.block.cache.MockFullBlockStaticPlane;
import de.jpx3.intave.block.physics.BlockPhysics;
import de.jpx3.intave.entity.type.EntityMetadataRegistry;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.dispatch.TestTeleportController;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.linker.OneForAll;
import de.jpx3.intave.module.nayoro.Nayoro;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.immutable.PlayerMovement;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerMovement;
import de.jpx3.intave.packet.contract.mutable.MutableVehicleMovePacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.entity.EntityPositionWirePacket;
import de.jpx3.intave.packet.wire.entity.MountEntityWirePacket;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.HitboxSize;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.Relative;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.share.Teleport;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import io.netty.buffer.Unpooled;
import org.bukkit.Location;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.RepetitionInfo;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.util.ArrayDeque;
import java.util.EnumSet;
import java.util.List;
import java.util.Queue;
import java.util.UUID;

import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARLONG;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.version.ProtocolVersions.*;
import static org.junit.jupiter.api.Assertions.*;

class EntityMountTrackerTest {
  private static final int PLAYER = 7;
  private static final Position RIDER_POSITION = new Position(0, 64, 0);
  private static final Position VEHICLE_TARGET = new Position(4, 67, -8);
  private final Queue<Packet> requests = new ArrayDeque<>();
  private NativeFeedbackTestSupport feedback;
  private User user;
  private Entity vehicle;

  @BeforeEach
  void setup() throws Exception {
    feedback = new NativeFeedbackTestSupport();
    feedback.linker.linkSubscriptionsIn(new EntityTracker());
    BlockPhysics.setup(MinecraftVersions.VER26_3);
  }

  @AfterEach
  void tearDown() throws Exception {
    if (user != null) UserRepository.unregisterUser(user.player());
    feedback.close();
  }

  private void connect(int protocol) {
    var world = FakeWorldFactory.createWorld((name, args) -> switch (name) {
      case "isChunkLoaded", "isChunkInUse" -> true;
      case "isThundering", "hasStorm" -> false;
      default -> null;
    });
    UUID id = UUID.randomUUID();
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      case "getUniqueId" -> id;
      case "getEntityId" -> PLAYER;
      case "teleport" -> throw new AssertionError("Mount acknowledgement must not teleport the player");
      default -> null;
    });
    user = UserFactory.createTestUserFor(player, (ignored, key) -> switch (key) {
      case "protocolVersion" -> protocol;
      case "blockCache" -> MockFullBlockStaticPlane.createWithHorizontalPlaneAt(63);
      default -> null;
    });
    UserRepository.manuallyRegisterUser(player, user);
    user.meta().movement().setLastPosition(new Position(0, 64, 0));
    vehicle = entity(10);
  }

  @RepeatedTest(VER_26_4_1 - VER_1_21_2 + 1)
  void saddleFeedbackAndFirstSeatDetermineHorseControl(RepetitionInfo repetition) {
    int protocol = VER_1_21_2 + repetition.getCurrentRepetition() - 1;
    connect(protocol);
    vehicle.spawnAt(RIDER_POSITION, protocol);
    mountLocalPlayer();
    var movement = user.meta().movement();
    assertSame(Simulators.MOUNT, movement.simulator());
    var mount = assertInstanceOf(Mountable.class, vehicle);
    assertSame(mount, movement.mount());
    assertTrue(movement.controlsMount());

    sendSaddle(protocol, true);
    driveMount();
    assertFalse(mount.hasStableControl());
    acknowledge();
    assertFalse(mount.hasStableControl());
    driveMount();
    assertTrue(mount.hasStableControl(), "Protocol " + protocol);
    // A look tick alone does not establish that the rider is steering.
    movement.completeClientTick();
    assertFalse(mount.hasStableControl());
    driveMount();
    sendSaddle(protocol, false);
    assertTrue(mount.hasStableControl());
    acknowledge();
    driveMount();
    assertFalse(mount.hasStableControl(), "Protocol " + protocol);
  }

  @RepeatedTest(2 * (VER_26_4_1 - VER_1_21_2 + 1))
  void itemSteeringRequiresAcknowledgedSaddleAndCorrectHandItem(RepetitionInfo repetition) {
    int index = repetition.getCurrentRepetition() - 1;
    int protocol = VER_1_21_2 + index / 2;
    boolean pig = index % 2 == 0;
    connect(protocol);
    vehicle = entity(11, pig ? "Pig" : "Strider");
    vehicle.spawnAt(RIDER_POSITION, protocol);
    mountLocalPlayer();
    var movement = user.meta().movement();
    var mount = assertInstanceOf(ItemSteeredEntity.class, vehicle);
    assertSame(mount, movement.mount());
    var inventory = user.meta().inventory().playerInventory();
    var carrot = new ItemStack(MinecraftKey.withDefaultNamespace("carrot_on_a_stick"), 1, protocol);
    var fungus = new ItemStack(MinecraftKey.withDefaultNamespace("warped_fungus_on_a_stick"), 1, protocol);
    inventory.updateHandEquipment(PlayerHand.MAIN_HAND, pig ? fungus : carrot).getAsBoolean();
    assertFalse(movement.controlsMount());
    var equip = inventory.updateHandEquipment(PlayerHand.OFF_HAND, pig ? carrot : fungus);
    assertFalse(movement.controlsMount());
    equip.getAsBoolean();
    assertTrue(movement.controlsMount());

    sendSaddle(protocol, true);
    driveMount();
    assertFalse(mount.hasStableControl());
    acknowledge();
    driveMount();
    assertTrue(mount.hasStableControl());
    int boostIndex = protocol >= VER_26_1_1 || pig && protocol < VER_1_21_5 ? 18 : 17;
    sendWithFeedback(Server.ENTITY_METADATA, roundTrip(CLIENTBOUND, Server.ENTITY_METADATA, protocol, buffer -> {
      VARINT.encode(buffer, vehicle.entityId());
      buffer.writeByte(boostIndex).writeByte(1);
      VARINT.encode(buffer, 180);
      buffer.writeByte(0xFF);
    }));
    assertEquals(1.0F, mount.boostFactor());
    assertFalse(mount.hasStableControl());
    acknowledge();
    assertTrue(mount.boostFactor() > 1.0F);
    assertFalse(mount.hasStableControl());
    driveMount();
    assertTrue(mount.hasStableControl());

    var unequip = inventory.updateHandEquipment(PlayerHand.OFF_HAND, null);
    assertFalse(movement.controlsMount());
    driveMount();
    assertFalse(mount.hasStableControl());
    unequip.getAsBoolean();
    var switchHand = inventory.updateHandEquipment(PlayerHand.MAIN_HAND, pig ? carrot : fungus);
    assertFalse(movement.controlsMount());
    switchHand.getAsBoolean();
    assertTrue(movement.controlsMount());
    assertFalse(mount.hasStableControl());
    driveMount();
    assertTrue(mount.hasStableControl());
    sendSaddle(protocol, false);
    acknowledge();
    driveMount();
    assertFalse(mount.hasStableControl());
  }

  @Test
  void newAnimalPredictionIsLimitedTo263() {
    for (String name : new String[]{"Camel", "camel_husk", "happy_ghast", "Nautilus", "ZombieNautilus"}) {
      EntityTypeData type = new EntityTypeData(name, HitboxSize.of(1.0F, 1.0F), 1, true, 0);
      assertFalse(Entity.create(1, type, false, VER_26_2) instanceof Mountable);
      assertTrue(Entity.create(1, type, false, VER_26_3) instanceof Mountable);
      assertFalse(Entity.create(1, type, false, VER_26_4) instanceof Mountable);
    }
  }

  @Test
  void camelRequiresConfirmedTimeAndWaitsForPoseTransitions() {
    connect(VER_26_3);
    vehicle = entity(11, "Camel");
    vehicle.spawnAt(RIDER_POSITION, VER_26_3);
    CamelEntity camel = assertInstanceOf(CamelEntity.class, vehicle);
    mountLocalPlayer();
    sendSaddle(VER_26_3, true);
    acknowledge();
    driveMount();
    assertFalse(camel.hasStableControl());
    sendWithFeedback(Server.UPDATE_TIME, roundTrip(CLIENTBOUND, Server.UPDATE_TIME, VER_26_3,
      out -> out.writeLong(1000L).writeByte(0)));
    assertFalse(camel.hasStableControl());
    acknowledge();
    assertTrue(camel.hasStableControl());
    sendWithFeedback(Server.ENTITY_METADATA, roundTrip(CLIENTBOUND, Server.ENTITY_METADATA, VER_26_3, out -> {
      VARINT.encode(out, vehicle.entityId());
      out.writeByte(20);
      VARINT.encode(out, EntityMetadataRegistry.forProtocol(VER_26_3).serializerId(EntityMetadataRegistry.ValueType.VAR_LONG));
      VARLONG.encode(out, -1000L);
      out.writeByte(255);
    }));
    assertFalse(camel.refusesSteering());
    acknowledge();
    assertTrue(camel.refusesSteering());
    for (int tick = 0; tick < 40; tick++) {
      camel.updatePoseAfterInput(true, false);
      camel.finishMove(true, true);
    }
    assertFalse(camel.hasStableControl());
    camel.updatePoseAfterInput(true, false);
    for (int tick = 0; tick < 52; tick++) {
      assertTrue(camel.refusesSteering());
      camel.finishMove(true, true);
    }
    assertFalse(camel.refusesSteering());
    camel.onRiderJump(90, false);
    camel.finishMove(false, false);
    assertEquals(0.0F, camel.jumpCharge(true));
    camel.onRiderJump(90, false);
    camel.finishMove(true, true);
    assertEquals(1.0F, camel.jumpCharge(true));
    camel.finishMove(true, false);
    assertEquals(54.0D, camel.recordedState().get(2).doubleValue());
  }

  @Test
  void nautilusDashIsConsumedOnceAndSurvivesARecordedCooldown() {
    connect(VER_26_3);
    vehicle = entity(11, "zombie_nautilus");
    vehicle.spawnAt(RIDER_POSITION, VER_26_3);
    NautilusEntity nautilus = assertInstanceOf(NautilusEntity.class, vehicle);
    mountLocalPlayer();
    sendSaddle(VER_26_3, true);
    driveMount();
    assertFalse(nautilus.hasStableControl());
    acknowledge();
    driveMount();
    assertTrue(nautilus.hasStableControl());
    nautilus.onRiderJump(90, true);
    nautilus.finishMove(false, false);
    assertEquals(0.0F, nautilus.jumpCharge(false));
    nautilus.onRiderJump(90, false);
    nautilus.finishMove(false, false);
    assertEquals(1.0F, nautilus.jumpCharge(false));
    nautilus.finishMove(false, false);
    assertEquals(0.0F, nautilus.jumpCharge(false));
    NautilusEntity restored = (NautilusEntity) entity(12, "zombie_nautilus");
    restored.restoreRecordedState(nautilus.recordedState(), false);
    for (int tick = 0; tick < 38; tick++) {
      restored.onRiderJump(90, false);
      restored.finishMove(false, false);
      assertEquals(0.0F, restored.jumpCharge(false));
    }
    restored.onRiderJump(90, false);
    restored.finishMove(false, false);
    assertEquals(1.0F, restored.jumpCharge(false));
    vehicle.onUpdate();
    sendAnimalFlag(20, true);
    acknowledge();
    assertEquals(39.0D, nautilus.recordedState().get(2).doubleValue());
  }

  @Test
  void happyGhastRequiresBodyEquipmentAndStopsWhenHeldStill() {
    connect(VER_26_3);
    vehicle = entity(11, "happy_ghast");
    vehicle.spawnAt(RIDER_POSITION, VER_26_3);
    HappyGhastEntity ghast = assertInstanceOf(HappyGhastEntity.class, vehicle);
    mountLocalPlayer();
    ItemStack harness = new ItemStack(MinecraftKey.withDefaultNamespace("red_harness"), 1, VER_26_3);
    Packet equipment = EntityEquipmentWirePacket.singleSlot(VER_26_3, vehicle.entityId(), EntityEquipmentPacket.Slot.BODY, harness);
    sendWithFeedback(Server.ENTITY_EQUIPMENT, roundTrip(CLIENTBOUND, Server.ENTITY_EQUIPMENT, VER_26_3,
      out -> WirePacketTestSupport.encodePayload(equipment, out)));
    driveMount();
    assertFalse(ghast.hasStableControl());
    acknowledge();
    driveMount();
    assertTrue(ghast.hasStableControl());
    sendAnimalFlag(19, true);
    assertTrue(user.meta().movement().controlsMount());
    acknowledge();
    assertFalse(user.meta().movement().controlsMount());
    assertFalse(ghast.hasStableControl());
    sendAnimalFlag(19, false);
    acknowledge();
    assertFalse(ghast.hasStableControl());
    driveMount();
    assertTrue(ghast.hasStableControl());
  }

  @Test
  void happyGhastTakeoverChecksDistanceFromTheEndOfTheFlight() throws Exception {
    connect(VER_26_3);
    var reports = feedback.captureReports();
    feedback.register(new Nayoro());
    feedback.register(new PacketLogging());
    var dispatcher = new MovementDispatcher();
    var check = ReflectionFactory.getReflectionFactory()
      .newConstructorForSerialization(Movement.class, Object.class.getConstructor()).newInstance();
    var enabled = Check.class.getDeclaredField("enabled");
    enabled.setAccessible(true);
    enabled.setBoolean(check, true);
    var physicsCheck = MovementDispatcher.class.getDeclaredField("physicsCheck");
    physicsCheck.setAccessible(true);
    physicsCheck.set(dispatcher, check);
    var controller = MovementDispatcher.class.getDeclaredField("teleportController");
    controller.setAccessible(true);
    Queue<Teleport> setbacks = new ArrayDeque<>();
    var teleports = new TestTeleportController(Runnable::run, setbacks::add);
    controller.set(dispatcher, teleports);
    feedback.linker.linkSubscription(new OneForAll<>(dispatcher), MovementDispatcher.class.getMethod(
      "classifyMovement", User.class, PlayerMovement.class, PacketReceiveEvent.class));
    feedback.linker.linkSubscription(new OneForAll<>(dispatcher), MovementDispatcher.class.getMethod(
      "filterMovement", User.class, MutablePlayerMovement.class, Cancellable.class));

    var movement = user.meta().movement();
    var seat = RIDER_POSITION.add(-1.7, 3.4, 0);
    movement.setPosition(seat);
    movement.setVerifiedLastPosition(seat, "Boarding");
    rideBehindDriver("happy_ghast", HitboxSize.of(4, 4), true);
    vehicle.setResponseTracingEnabled(true);

    for (int step = 0; step < 20; step++) {
      sendWithFeedback(Server.REL_ENTITY_MOVE, roundTrip(CLIENTBOUND, Server.REL_ENTITY_MOVE, VER_26_3, out -> {
        VARINT.encode(out, vehicle.entityId());
        VARINT.encode(out, 0);
        out.writeShort(3 * 4096).writeZero(4);
      }));
      if (step == 0) {
        tickEntities(1);
        assertEquals(RIDER_POSITION, movement.verifiedLastPosition());
      }
      acknowledge();
      tickEntities(3);
    }
    var destination = new Position(60, 64, 0);
    assertEquals(destination, vehicle.position.toPosition());
    assertFalse(movement.controlsMount());
    // Removing the driver holds the Happy Ghast still for ten ticks before control resumes.
    sendAnimalFlag(19, true);
    acknowledge();
    mountLocalPlayer();
    tickEntities(10);
    sendAnimalFlag(19, false);
    acknowledge();
    assertTrue(movement.controlsMount());
    assertNull(movement.mountInterpolation());

    assertFalse(vehicleMoveCancelled(destination));
    assertTrue(reports.isEmpty());
    assertFalse(vehicleMoveCancelled(destination.add(50, 0, 0)));
    assertTrue(setbacks.isEmpty());
    assertTrue(vehicleMoveCancelled(destination.add(50.01, 0, 0)));
    assertEquals(1, reports.size());
    assertEquals(1, setbacks.size());
    Teleport setback = setbacks.remove();
    assertTrue(setback.isVehicleCorrection());
    assertEquals(destination, setback.change().position());
    assertSame(setback, movement.pendingTeleports.get().getFirst());
    assertTrue(movement.inRecovery);
    assertEquals(destination, movement.verifiedLastPosition());

    teleports.beforeTeleportTransactionReceive(user, setback);
    assertFalse(vehicleMoveCancelled(destination));
    teleports.afterTeleportTransactionReceive(user, setback);
    assertTrue(setback.wasAccepted());
    assertFalse(movement.inRecovery);
    assertTrue(movement.pendingTeleports.get().isEmpty());
    assertTrue(setbacks.isEmpty());
  }

  @Test
  void camelPassengerFollowsDisplayedPositionOnlyUntilTakingControl() {
    connect(VER_26_3);
    rideBehindDriver("Camel", HitboxSize.of(1.7F, 2.375F), true);
    var movement = user.meta().movement();
    vehicle.setPositionAndRotationEntityLiving(3, 64, 0, 3);
    tickEntities(1);
    assertEquals(1, movement.verifiedLastPosition().getX(), 1.0E-6);
    assertEquals(vehicle.position.toPosition(), movement.position());
    mountLocalPlayer();
    var target = new Position(3, 64, 0);
    assertEquals(target, movement.verifiedLastPosition());
    tickEntities(1);
    assertEquals(2, vehicle.position.posX, 1.0E-6);
    assertEquals(target, movement.verifiedLastPosition());
  }

  @Test
  void boatPassengerTracksTheBoatUntilTheDriverLeaves() {
    connect(VER_26_3);
    rideBehindDriver("oak_boat", HitboxSize.of(1.375F, 0.5625F), false);
    vehicle.setPosition(3, 64, 0);
    tickEntities(1);
    var movement = user.meta().movement();
    assertEquals(new Position(3, 64, 0), movement.verifiedLastPosition());
    mountLocalPlayer();
    vehicle.setPosition(6, 64, 0);
    tickEntities(1);
    assertEquals(new Position(3, 64, 0), movement.verifiedLastPosition());
  }

  private void rideBehindDriver(String name, HitboxSize size, boolean living) {
    var connection = user.meta().connection();
    vehicle = Entity.create(11, new EntityTypeData(name, size, 1, living, 0), false, user.protocolVersion());
    vehicle.spawnAt(RIDER_POSITION, user.protocolVersion());
    if (vehicle instanceof Mountable mount) {
      mount.setSaddled(true);
    }
    connection.enterEntity(vehicle);
    var driver = new Entity(20, new EntityTypeData("Player", HitboxSize.of(0.6F, 1.8F), 2, true, 0), true);
    connection.enterEntity(driver);
    passengers(vehicle.entityId(), driver.entityId(), PLAYER);
    acknowledge();
  }

  private void tickEntities(int count) {
    for (int tick = 0; tick < count; tick++) {
      Packet packet = WirePackets.createPlayPacket(Client.CLIENT_TICK_END, user.protocolVersion());
      PacketEventBus.dispatch(new PacketReceiveEvent(user, packet));
    }
  }

  private boolean vehicleMoveCancelled(Position position) {
    MutableVehicleMovePacket packet = WirePackets.createPlayPacket(Client.VEHICLE_MOVE, user.protocolVersion());
    packet.setPosition(position);
    packet.setRotation(Rotation.zero());
    var event = new PacketReceiveEvent(user, packet);
    PacketEventBus.dispatch(event);
    return event.isCancelled();
  }

  private void sendAnimalFlag(int index, boolean value) {
    sendWithFeedback(Server.ENTITY_METADATA, roundTrip(CLIENTBOUND, Server.ENTITY_METADATA, VER_26_3, out -> {
      VARINT.encode(out, vehicle.entityId());
      out.writeByte(index);
      VARINT.encode(out, EntityMetadataRegistry.forProtocol(VER_26_3).serializerId(EntityMetadataRegistry.ValueType.BOOLEAN));
      out.writeBoolean(value).writeByte(255);
    }));
  }

  private void driveMount() {
    var movement = user.meta().movement();
    int ticks = vehicle instanceof StriderEntity ? 5 : 3;
    for (int tick = 0; tick < ticks; tick++) {
      movement.recordRiderPosition(Rotation.zero());
      movement.mount().finishMove(true, true);
      movement.completeClientTick();
    }
  }

  private void sendSaddle(int protocol, boolean equipped) {
    if (protocol < VER_1_21_5) {
      if (vehicle instanceof ItemSteeredEntity) {
        sendWithFeedback(Server.ENTITY_METADATA, roundTrip(CLIENTBOUND, Server.ENTITY_METADATA, protocol, buffer -> {
          VARINT.encode(buffer, vehicle.entityId());
          buffer.writeByte(vehicle instanceof PigEntity ? 17 : 19).writeByte(8).writeBoolean(equipped).writeByte(0xFF);
        }));
      } else {
        sendHorseFlags(protocol, equipped ? 0x06 : 0x02);
      }
      return;
    }
    var saddle = equipped ? new ItemStack(MinecraftKey.withDefaultNamespace("saddle"), 1, protocol) : null;
    var equipment = EntityEquipmentWirePacket.singleSlot(protocol, vehicle.entityId(), EntityEquipmentPacket.Slot.SADDLE, saddle);
    Packet decoded = roundTrip(CLIENTBOUND, Server.ENTITY_EQUIPMENT, protocol,
      buffer -> WirePacketTestSupport.encodePayload(equipment, buffer));
    sendWithFeedback(Server.ENTITY_EQUIPMENT, decoded);
  }

  private void sendHorseFlags(int protocol, int flags) {
    sendWithFeedback(Server.ENTITY_METADATA, roundTrip(CLIENTBOUND, Server.ENTITY_METADATA, protocol, buffer -> {
      VARINT.encode(buffer, vehicle.entityId());
      buffer.writeByte(17).writeByte(0).writeByte(flags).writeByte(0xFF);
    }));
  }

  @Test
  void horseFlagsCannotOverrideTheSaddleEquipmentSlot() {
    connect(VER_1_21_5);
    vehicle.spawnAt(RIDER_POSITION, VER_1_21_5);
    mountLocalPlayer();
    var mount = assertInstanceOf(Mountable.class, vehicle);
    sendHorseFlags(VER_1_21_5, 0x06);
    acknowledge();
    driveMount();
    assertFalse(mount.hasStableControl());
    sendSaddle(VER_1_21_5, true);
    acknowledge();
    driveMount();
    sendHorseFlags(VER_1_21_5, 0x02);
    acknowledge();
    assertTrue(mount.hasStableControl());
  }

  @Test
  void mountingWaitsForAcknowledgementAndIncludesTheUntrackedLocalPlayer() {
    connect(VER_26_3);
    assertNull(user.meta().connection().clientEntityById(PLAYER));
    passengers(vehicle.entityId(), PLAYER);
    assertFalse(user.meta().movement().isInVehicle());
    acknowledge();
    assertSame(vehicle, user.meta().movement().vehicle());
    assertEquals(List.of(PLAYER), user.meta().connection().sittingOn(vehicle.entityId()));
  }

  @RepeatedTest(VER_26_4_1 - VER_1_21_2 + 1)
  void boardingInheritsOnlyTheRemainingPathAndSearchDoesNotAdvanceTheTracker(RepetitionInfo repetition) {
    int protocol = VER_1_21_2 + repetition.getCurrentRepetition() - 1;
    connect(protocol);
    vehicle.spawnAt(RIDER_POSITION, protocol);
    vehicle.setPositionAndRotationEntityLiving(3, 64, 0, 3);
    vehicle.onUpdate(1f);
    var movement = user.meta().movement();
    passengers(vehicle.entityId(), PLAYER);
    assertNull(movement.mountInterpolation());
    acknowledge();
    var path = movement.mountInterpolation();
    assertNotNull(path);
    assertEquals(1, path.position().getX(), 1.0E-6);
    assertEquals(new Position(3, 64, 0), movement.verifiedLastPosition());
    var first = path.step(user, movement);
    assertEquals(2, first.position().getX(), 1.0E-6);
    assertEquals(first, path.step(user, movement));
    assertSame(path, movement.mountInterpolation());
    assertEquals(1, vehicle.position.posX, 1.0E-6);
    var last = first.afterTravel(first.position()).step(user, movement);
    assertFalse(last.active());
    assertEquals(3, last.position().getX(), 1.0E-6);
    assertNull(last.afterTravel(last.position()));
    passengers(vehicle.entityId());
    acknowledge();
    assertNull(movement.mountInterpolation());
  }

  @RepeatedTest(VER_26_4_1 - VER_1_21_2 + 1)
  void takingOverTheFirstSeatInheritsMotionOnceAndLosingItDropsThePath(RepetitionInfo repetition) {
    int protocol = VER_1_21_2 + repetition.getCurrentRepetition() - 1;
    connect(protocol);
    vehicle.spawnAt(RIDER_POSITION, protocol);
    vehicle.setPositionAndRotationEntityLiving(3, 64, 0, 3);
    var other = entity(20);
    var movement = user.meta().movement();
    passengers(vehicle.entityId(), other.entityId(), PLAYER);
    acknowledge();
    assertNull(movement.mountInterpolation());
    passengers(vehicle.entityId(), PLAYER, other.entityId());
    acknowledge();
    var path = movement.mountInterpolation();
    assertNotNull(path);
    passengers(vehicle.entityId(), PLAYER, other.entityId());
    acknowledge();
    assertSame(path, movement.mountInterpolation());
    passengers(vehicle.entityId(), other.entityId(), PLAYER);
    acknowledge();
    assertNull(movement.mountInterpolation());
    assertFalse(movement.canValidateMount());
  }

  @RepeatedTest(VER_26_4_1 - VER_1_21_2 + 1)
  void movingAnimalKeepsConfirmedMotionAndPathOnBoarding(RepetitionInfo repetition) {
    int protocol = VER_1_21_2 + repetition.getCurrentRepetition() - 1;
    connect(protocol);
    vehicle.spawnAt(RIDER_POSITION, protocol);
    EntityVelocityPacket velocity = roundTrip(CLIENTBOUND, Server.ENTITY_VELOCITY, protocol, output -> {
      VARINT.encode(output, vehicle.entityId());
      if (protocol < VER_1_21_9) {
        output.writeShort(1000).writeShort(0).writeShort(0);
      } else {
        Motion.LOW_PRECISION_STREAM_CODEC.encode(output, new Motion(0.125, 0, 0));
      }
    });
    sendWithFeedback(Server.ENTITY_VELOCITY, velocity);
    var mount = (Mountable) vehicle;
    assertEquals(Motion.newEmpty(), mount.boardingMotion());
    acknowledge();
    var packet = roundTrip(CLIENTBOUND, Server.REL_ENTITY_MOVE, protocol, output -> {
      VARINT.encode(output, vehicle.entityId());
      if (protocol < VER_26_3) {
        output.writeShort(12288).writeShort(0).writeShort(0).writeBoolean(true);
      } else {
        VARINT.encode(output, 5); // on ground, two steps
        if (protocol >= VER_26_4) {
          output.writeBoolean(false);
        }
        VARINT.encode(output, 2);
        output.writeShort(8192).writeShort(0).writeShort(0);
        VARINT.encode(output, 1);
        output.writeShort(0).writeShort(0).writeShort(4096);
      }
    });
    sendTrackedMove(Server.REL_ENTITY_MOVE, packet);
    mountLocalPlayer();
    var movement = user.meta().movement();
    assertTrue(movement.lastOnGround());
    assertEquals(velocity.copyMotion(), movement.mutableBaseMotionCopy());
    MountInterpolation path = movement.mountInterpolation();
    assertEquals(protocol < VER_26_3 ? new Position(3, 64, 0) : new Position(2, 64, 1), path.target());
    assertEquals(new Position(1, 64, 0), path.step(user, movement).position());
    var buffer = Unpooled.buffer();
    try {
      MountInterpolation.STREAM_CODEC.encode(buffer, path);
      MountInterpolation restored = MountInterpolation.STREAM_CODEC.decode(buffer);
      assertEquals(path, restored);
      assertEquals(path.step(user, movement), restored.step(user, movement));
      assertFalse(buffer.isReadable());
    } finally {
      buffer.release();
    }
    var branch = movement.mutableView();
    branch.setMountInterpolation(path.step(user, branch));
    assertSame(path, movement.mountInterpolation());
    assertSame(path, movement.immutableCopy().mountInterpolation());
    branch.commitTo(movement);
    assertEquals(new Position(1, 64, 0), movement.mountInterpolation().position());
  }

  @RepeatedTest(VER_26_4_1 - VER_1_21_2 + 1)
  void lastIdleStepDampsVelocityOnlyWhenInterpolationPrecedesTheBaseTick(RepetitionInfo repetition) {
    int protocol = VER_1_21_2 + repetition.getCurrentRepetition() - 1;
    connect(protocol);
    var mount = (MountEntity) vehicle;
    mount.spawnAt(RIDER_POSITION, protocol);
    mount.setIdleMotion(new Motion(0.125, 0, 0));
    mount.setPositionAndRotationEntityLiving(3, 64, 0, 3);
    for (int tick = 0; tick < 3; tick++) {
      boolean wasInterpolating = mount.isInterpolating();
      mount.onUpdate();
      mount.tickIdleMotion(wasInterpolating);
    }
    assertFalse(mount.isInterpolating());
    assertEquals(protocol < VER_26_3 ? 0.125 : 0.125 * 0.98, mount.boardingMotion().motionX, 1.0E-9);
  }

  @RepeatedTest(VER_26_4_1 - VER_1_21_2 + 1)
  void lookOnlyBeforeBoardingUsesTheClientsPositionAndRemainingTicks(RepetitionInfo repetition) {
    int protocol = VER_1_21_2 + repetition.getCurrentRepetition() - 1;
    connect(protocol);
    vehicle.spawnAt(RIDER_POSITION, protocol);
    vehicle.setPositionAndRotationEntityLiving(3, 64, 0, 3);
    vehicle.onUpdate();
    var look = roundTrip(CLIENTBOUND, Server.ENTITY_LOOK, protocol, output -> {
      VARINT.encode(output, vehicle.entityId());
      if (protocol >= VER_26_3) {
        output.writeBoolean(true).writeByte(0).writeByte(0);
      } else {
        output.writeByte(0).writeByte(0).writeBoolean(true);
      }
    });
    sendTrackedMove(Server.ENTITY_LOOK, look);
    mountLocalPlayer();
    var path = user.meta().movement().mountInterpolation();
    boolean usesCurrent = protocol >= VER_1_21_5 && protocol < VER_1_21_9;
    assertEquals(usesCurrent ? 1 : 3, path.target().getX(), 1.0E-6);
    assertEquals(protocol < VER_1_21_9 ? 3 : 2, path.steps());
  }

  @RepeatedTest(VER_26_4_1 - VER_1_21_2 + 1)
  void relativeTeleportBeforeBoardingMeasuresTheSnapBoundaryFromThePendingTarget(RepetitionInfo repetition) {
    int protocol = VER_1_21_2 + repetition.getCurrentRepetition() - 1;
    connect(protocol);
    vehicle.spawnAt(RIDER_POSITION, protocol);
    vehicle.setPositionAndRotationEntityLiving(3, 64, 0, 3);
    vehicle.onUpdate();
    Packet packet = roundTrip(CLIENTBOUND, Server.ENTITY_TELEPORT, protocol, output -> {
      VARINT.encode(output, vehicle.entityId());
      Position.STREAM_CODEC.encode(output, new Position(64, 64, 0));
      Motion.STREAM_CODEC.encode(output, Motion.newEmpty());
      Rotation.STREAM_CODEC.encode(output, Rotation.zero());
      Relative.FLAGS_STREAM_CODEC.encode(output, EnumSet.of(Relative.X));
      output.writeBoolean(true);
    });
    sendTrackedMove(Server.ENTITY_TELEPORT, packet);
    mountLocalPlayer();
    var path = user.meta().movement().mountInterpolation();
    assertNotNull(path);
    assertEquals(1.0, path.position().getX(), 1.0E-6);
    assertEquals(67.0, path.target().getX(), 1.0E-6);
  }

  @RepeatedTest(VER_26_4_1 - VER_1_21_2 + 1)
  void relativeMountTeleportStartsAtTheLastMoveBeforeFeedback(RepetitionInfo repetition) {
    int protocol = VER_1_21_2 + repetition.getCurrentRepetition() - 1;
    connect(protocol);
    vehicle.spawnAt(RIDER_POSITION, protocol);
    mountLocalPlayer();
    var movement = user.meta().movement();
    var mount = movement.mount();
    mount.setSaddled(true);
    driveMount();
    assertTrue(mount.hasStableControl());
    Packet packet = roundTrip(CLIENTBOUND, Server.ENTITY_TELEPORT, protocol, output -> {
      VARINT.encode(output, vehicle.entityId());
      Position.STREAM_CODEC.encode(output, new Position(8, 70, -2));
      Motion.STREAM_CODEC.encode(output, new Motion(0.125, 0, 0));
      Rotation.STREAM_CODEC.encode(output, new Rotation(15, 0));
      Relative.FLAGS_STREAM_CODEC.encode(output, EnumSet.of(Relative.X, Relative.Z, Relative.DELTA_X, Relative.Y_ROT));
      output.writeBoolean(true);
    });
    sendWithFeedback(Server.ENTITY_TELEPORT, packet);
    assertFalse(mount.hasStableControl());
    assertNull(movement.mountInterpolation());
    Position start = new Position(1, 64, 1);
    movement.setVerifiedLastPosition(start, "Pending movement");
    movement.setBaseMotion(0.25, 0.2, 0.1);
    movement.setRotation(30, 20);
    movement.recordRiderPosition(new Rotation(45, -10));
    acknowledge();
    assertFalse(mount.hasStableControl());
    assertEquals(start, movement.mountInterpolation().position());
    assertEquals(new Position(9, 70, -1), movement.verifiedLastPosition());
    assertEquals(movement.verifiedLastPosition(), movement.mountInterpolation().target());
    assertEquals(new Motion(0.375, 0, 0), movement.mutableBaseMotionCopy());
    assertEquals(new Rotation(60, 0), movement.vehicleRotation());
    assertEquals(new Rotation(30, 20), movement.rotation());
    assertFalse(movement.consumeMountTeleportEcho(movement.verifiedLastPosition()));
  }

  @RepeatedTest(VER_26_4_1 - VER_1_21_2 + 1)
  void repeatedTargetsAndRedirectsFollowClientInterpolationRules(RepetitionInfo repetition) {
    int protocol = VER_1_21_2 + repetition.getCurrentRepetition() - 1;
    connect(protocol);
    var movement = user.meta().movement();
    var target = new Position(3, 64, 0);
    var first = MountInterpolation.start(RIDER_POSITION, target).step(user, movement);
    MountInterpolation path = first.afterTravel(first.position());
    var repeated = path.redirect(target, true, protocol);
    if (protocol < VER_1_21_9) {
      assertEquals(3, repeated.steps());
    } else {
      assertSame(path, repeated);
    }
    var redirect = path.redirect(new Position(3, 64, 3), true, protocol);
    var next = redirect.step(user, movement);
    if (protocol < VER_26_3) {
      assertEquals(5.0 / 3.0, next.position().getX(), 1.0E-6);
      assertEquals(1.0, next.position().getZ(), 1.0E-6);
    } else {
      assertEquals(protocol == VER_26_3 ? 2.0 : 8.0 / 3.0, next.position().getX(), 1.0E-6);
      assertEquals(0.0, next.position().getZ(), 1.0E-6);
    }
    assertEquals(new Position(3, 64, 3), next.target());
  }

  @RepeatedTest(VER_26_4_1 - VER_1_21_2 + 1)
  void interpolationAccountsForTravelAndBlockedDestinations(RepetitionInfo repetition) {
    int protocol = VER_1_21_2 + repetition.getCurrentRepetition() - 1;
    connect(protocol);
    var movement = user.meta().movement();
    var first = MountInterpolation.start(RIDER_POSITION, new Position(3, 64, 0)).step(user, movement);
    var driven = first.afterTravel(first.position().add(0.125, 0, 0)).step(user, movement);
    assertEquals(protocol < VER_1_21_5 ? 3.0 : 3.125, driven.target().getX(), 1.0E-6);
    assertEquals(protocol < VER_1_21_5 ? 2.0625 : 2.125, driven.position().getX(), 1.0E-6);
    var tiny = first.afterTravel(first.position().add(0.001, 0, 0)).step(user, movement);
    assertEquals(protocol >= VER_1_21_5 && protocol < VER_26_3 ? 3.001 : 3.0, tiny.target().getX(), 1.0E-6);
    var blocked = first.afterTravel(first.position().add(0, -0.5, 0)).step(user, movement);
    assertEquals(protocol == VER_1_21_5 ? 63.5 : 64.0, blocked.target().getY(), 1.0E-6);
  }

  @RepeatedTest(VER_26_4_1 - VER_1_21_2 + 1)
  void onlyTeleportsBeyondSixtyFourBlocksSnapAndEchoOnce(RepetitionInfo repetition) {
    int protocol = VER_1_21_2 + repetition.getCurrentRepetition() - 1;
    connect(protocol);
    vehicle.spawnAt(RIDER_POSITION, protocol);
    mountLocalPlayer();
    var movement = user.meta().movement();
    movement.setVerifiedLastPosition(RIDER_POSITION, "Boarded");
    var edge = new Position(64, 64, 0);
    sendWithFeedback(Server.ENTITY_TELEPORT, EntityPositionWirePacket.teleport(protocol, vehicle.entityId(), edge));
    acknowledge();
    assertNotNull(movement.mountInterpolation());
    assertFalse(movement.consumeMountTeleportEcho(edge));
    var far = new Position(128.001, 64, 0);
    sendWithFeedback(Server.ENTITY_TELEPORT, EntityPositionWirePacket.teleport(protocol, vehicle.entityId(), far));
    acknowledge();
    assertNull(movement.mountInterpolation());
    assertTrue(movement.consumeMountTeleportEcho(far));
    assertFalse(movement.consumeMountTeleportEcho(far));
  }

  @Test
  void clientsBeforeTickEndKeepExistingMountBehavior() {
    int protocol = VER_1_21;
    connect(protocol);
    vehicle.spawnAt(RIDER_POSITION, protocol);
    vehicle.setPositionAndRotationEntityLiving(3, 64, 0, 3);
    mountLocalPlayer();
    var movement = user.meta().movement();
    assertNull(movement.mountInterpolation());
    sendWithFeedback(Server.ENTITY_TELEPORT, EntityPositionWirePacket.teleport(protocol, vehicle.entityId(), VEHICLE_TARGET));
    acknowledge();
    assertNull(movement.mountInterpolation());
  }

  @Test
  void legacyRiderFollowsVehicleOnModernServer() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    connect(VER_1_8);
    assertRiderPositionAfterTick(Client.LOOK, VEHICLE_TARGET);
  }

  @Test
  void vehicleMoveClientKeepsRiderPositionOnLegacyServer() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    connect(VER_1_9);
    assertRiderPositionAfterTick(Client.LOOK, RIDER_POSITION);
  }

  @Test
  void tickEndClientKeepsRiderPositionOnLegacyServer() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    connect(VER_1_21_2);
    assertRiderPositionAfterTick(Client.CLIENT_TICK_END, RIDER_POSITION);
  }

  private void assertRiderPositionAfterTick(Client tick, Position expected) {
    var movement = user.meta().movement();
    movement.setVehicle(vehicle);
    movement.setPosition(RIDER_POSITION);
    movement.setLastPosition(RIDER_POSITION);
    movement.setVerifiedLastPosition(RIDER_POSITION, "Mounted");
    movement.setPast(TELEPORT, 10);
    vehicle.setPositionAndRotationEntityLiving(VEHICLE_TARGET.getX(), VEHICLE_TARGET.getY(), VEHICLE_TARGET.getZ(), 3);

    PacketEventBus.dispatch(new PacketReceiveEvent(user, WirePackets.createPlayPacket(tick, user.protocolVersion())));

    assertEquals(1, vehicle.ticksAlive);
    assertEquals(expected, movement.position());
    assertEquals(expected, movement.lastPosition());
    assertEquals(expected, movement.verifiedLastPosition());
  }

  @Test
  void repeatedUpdatesAndAnotherPassengerDoNotResetTheRider() {
    connect(VER_26_3);
    mountLocalPlayer();
    user.meta().movement().invalidVehiclePositionTicks = 17;
    Entity passenger = entity(11);
    passengers(vehicle.entityId(), PLAYER);
    passengers(vehicle.entityId(), PLAYER, passenger.entityId());
    acknowledge();
    assertEquals(17, user.meta().movement().invalidVehiclePositionTicks);
    acknowledge();
    assertEquals(17, user.meta().movement().invalidVehiclePositionTicks);
    assertSame(vehicle, passenger.vehicle());
    assertEquals(List.of(passenger), vehicle.passengers());
  }

  @Test
  void emptyUpdateClearsLocalVehicleAndBothMountIndexes() {
    connect(VER_26_3);
    mountLocalPlayer();
    passengers(vehicle.entityId());
    acknowledge();
    assertFalse(user.meta().movement().isInVehicle());
    assertNull(user.meta().connection().vehicleOf(PLAYER));
    assertTrue(user.meta().connection().sittingOn(vehicle.entityId()).isEmpty());
  }

  @Test
  void queuedMountThenDismountUsesAcknowledgedState() {
    connect(VER_26_3);
    passengers(vehicle.entityId(), PLAYER);
    passengers(vehicle.entityId());
    acknowledge();
    assertTrue(user.meta().movement().isInVehicle());
    acknowledge();
    assertFalse(user.meta().movement().isInVehicle());
    assertNull(user.meta().connection().vehicleOf(PLAYER));
  }

  @Test
  void switchingVehiclesRemovesOldMembershipAndIgnoresOldVehicleRemoval() {
    connect(VER_26_3);
    mountLocalPlayer();
    Entity next = entity(12);
    passengers(next.entityId(), PLAYER);
    passengers(vehicle.entityId());
    acknowledge();
    assertSame(next, user.meta().movement().vehicle());
    assertTrue(user.meta().connection().sittingOn(vehicle.entityId()).isEmpty());
    acknowledge();
    assertSame(next, user.meta().movement().vehicle());
    assertEquals(next.entityId(), user.meta().connection().vehicleOf(PLAYER));
  }

  @Test
  void packetSnapshotCannotChangeWhileWaitingForFeedback() {
    connect(VER_26_3);
    int[] ids = {PLAYER};
    passengers(vehicle.entityId(), ids);
    ids[0] = 9999;
    acknowledge();
    assertSame(vehicle, user.meta().movement().vehicle());
  }

  @Test
  void trackedPassengersFollowOrderRemovalAndVehicleSwitches() {
    connect(VER_26_3);
    Entity first = entity(11);
    Entity second = entity(12);
    Entity otherVehicle = entity(13);
    passengers(vehicle.entityId(), 11, 12);
    passengers(vehicle.entityId(), 12, 11);
    acknowledge();
    acknowledge();
    assertEquals(List.of(second, first), vehicle.passengers());
    passengers(otherVehicle.entityId(), 11);
    acknowledge();
    assertEquals(List.of(second), vehicle.passengers());
    assertSame(otherVehicle, first.vehicle());
    assertEquals(List.of(12), user.meta().connection().sittingOn(vehicle.entityId()));
    passengers(otherVehicle.entityId());
    acknowledge();
    assertNull(first.vehicle());
    assertNull(user.meta().connection().vehicleOf(11));
  }

  @Test
  void unknownAndDestroyedVehiclesAndPassengersAreIgnored() {
    connect(VER_26_3);
    passengers(9999, PLAYER);
    acknowledge();
    assertFalse(user.meta().movement().isInVehicle());
    user.meta().connection().removeClientEntity(vehicle);
    passengers(vehicle.entityId(), PLAYER);
    acknowledge();
    assertFalse(user.meta().movement().isInVehicle());
    Entity present = entity(12);
    passengers(present.entityId(), 9999);
    acknowledge();
    assertTrue(present.passengers().isEmpty());
    assertNull(user.meta().connection().vehicleOf(9999));
  }

  @Test
  void delayedRemovalOnlyDropsTheOriginalSpawn() {
    connect(VER_26_3);
    Entity destroyed = entity(11);
    Entity previous = entity(12);
    var connection = user.meta().connection();
    Entity respawned = entity(12);
    assertTrue(connection.removeClientEntity(destroyed));
    assertFalse(connection.removeClientEntity(previous));
    assertNull(connection.clientEntityById(destroyed.entityId()));
    assertSame(respawned, connection.clientEntityById(12));
  }

  @Test
  void legacyAttachmentAlsoClearsTheLocalPlayerWithoutATrackedEntity() {
    connect(VER_1_8);
    sendWithFeedback(Server.ATTACH_ENTITY, attachment(vehicle.entityId(), true));
    sendWithFeedback(Server.ATTACH_ENTITY, attachment(-1, true));
    assertFalse(user.meta().movement().isInVehicle());
    acknowledge();
    assertSame(vehicle, user.meta().movement().vehicle());
    acknowledge();
    assertFalse(user.meta().movement().isInVehicle());
    assertNull(user.meta().connection().vehicleOf(PLAYER));
  }

  @Test
  void legacyLeashAndCancelledAttachmentsRequestNoFeedback() {
    connect(VER_1_8);
    assertEquals(1, send(Server.ATTACH_ENTITY, attachment(vehicle.entityId(), false), false).size());
    assertTrue(send(Server.ATTACH_ENTITY, attachment(vehicle.entityId(), true), true).isEmpty());
    assertEquals(0, user.meta().connection().feedbackQueue().size());
    assertFalse(user.meta().movement().isInVehicle());
  }

  @Test
  void modernLeashAndCancelledPassengerListsRequestNoFeedback() {
    connect(VER_1_9);
    assertEquals(1, send(Server.ATTACH_ENTITY, attachment(vehicle.entityId(), false), false).size());
    var mount = new MountEntityWirePacket(vehicle.entityId(), new int[]{PLAYER});
    assertTrue(send(Server.MOUNT, mount, true).isEmpty());
    assertEquals(0, user.meta().connection().feedbackQueue().size());
    assertFalse(user.meta().movement().isInVehicle());
  }

  private Packet attachment(int vehicleId, boolean mount) {
    return roundTrip(CLIENTBOUND, Server.ATTACH_ENTITY, user.protocolVersion(), out -> {
      out.writeInt(PLAYER).writeInt(vehicleId);
      if (user.protocolVersion() < VER_1_9) out.writeByte(mount ? 0 : 1);
    });
  }

  private void passengers(int vehicleId, int... ids) {
    sendWithFeedback(Server.MOUNT, new MountEntityWirePacket(vehicleId, ids));
  }

  private List<Packet> send(Server type, Packet packet, boolean cancelled) {
    assertSame(type, packet.type());
    if (type == Server.ENTITY_TELEPORT && !cancelled) {
      return sendTeleport(packet);
    }
    var event = new PacketSendEvent(user, packet, cancelled);
    var sent = PacketEventBus.dispatch(event);
    assertFalse(event.dirty());
    return sent;
  }

  private List<Packet> sendTeleport(Packet packet) {
    var before = Unpooled.buffer();
    var after = Unpooled.buffer();
    try {
      WirePacketTestSupport.encodePayload(packet, before);
      var event = new PacketSendEvent(user, packet);
      var sent = PacketEventBus.dispatch(event);
      assertFalse(event.isCancelled());
      WirePacketTestSupport.encodePayload(packet, after);
      assertEquals(before, after);
      return sent;
    } finally {
      before.release();
      after.release();
    }
  }

  private void sendTrackedMove(Server type, Packet packet) {
    var sent = send(type, packet, false);
    assertSame(packet, sent.get(0));
    if (sent.size() == 2) {
      requests.add(sent.get(1));
      acknowledge();
    }
  }

  private void sendWithFeedback(Server type, Packet packet) {
    var sent = send(type, packet, false);
    assertEquals(2, sent.size());
    assertSame(packet, sent.get(0));
    NativeFeedbackTestSupport.assertFeedbackType(user.protocolVersion(), sent.get(1).type(), true);
    requests.add(sent.get(1));
  }

  private void mountLocalPlayer() {
    passengers(vehicle.entityId(), PLAYER);
    acknowledge();
  }

  private void acknowledge() {
    var reply = NativeFeedbackTestSupport.acknowledgement(user, requests.remove());
    PacketEventBus.dispatch(reply);
    assertTrue(reply.isCancelled());
  }

  private Entity entity(int id) {
    return entity(id, "Horse");
  }

  private Entity entity(int id, String name) {
    EntityTypeData type = new EntityTypeData(name, HitboxSize.of(1.4F, 1.6F), 1, true, 0);
    Entity entity = Entity.create(id, type, false, user.protocolVersion());
    entity.setPosition(0, 64, 0);
    user.meta().connection().enterEntity(entity);
    return entity;
  }
}

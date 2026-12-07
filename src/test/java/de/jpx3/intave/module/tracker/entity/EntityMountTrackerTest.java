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

package de.jpx3.intave.module.tracker.entity;

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.block.cache.MockFullBlockStaticPlane;
import de.jpx3.intave.block.physics.BlockPhysics;
import de.jpx3.intave.entity.size.HitboxSize;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.entity.MountEntityWirePacket;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.Location;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.UUID;

import static de.jpx3.intave.check.movement.physics.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.user.meta.ProtocolMetadata.*;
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
    Entity.setup();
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

  @Test
  void mountingWaitsForAcknowledgementAndIncludesTheUntrackedLocalPlayer() {
    connect(VER_26_3);
    assertNull(user.meta().connection().entityBy(PLAYER));
    passengers(vehicle.entityId(), PLAYER);
    assertFalse(user.meta().movement().isInVehicle());
    acknowledge();
    assertSame(vehicle, user.meta().movement().vehicle());
    assertEquals(List.of(PLAYER), user.meta().connection().sittingOn(vehicle.entityId()));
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
    user.meta().connection().markForDeletion(vehicle.entityId());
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
  void batchedRemovalOnlyDropsEntitiesThatAreStillMarked() {
    connect(VER_26_3);
    Entity destroyed = entity(11);
    entity(12);
    var connection = user.meta().connection();
    connection.markForDeletion(destroyed.entityId());
    connection.markForDeletion(12);
    Entity respawned = entity(12);
    connection.removeEntitiesIfMarked(new int[]{destroyed.entityId(), 12});
    assertNull(connection.entityBy(destroyed.entityId()));
    assertSame(respawned, connection.entityBy(12));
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
    var event = new PacketSendEvent(user, packet, cancelled);
    var sent = PacketEventBus.dispatch(event);
    assertFalse(event.dirty());
    return sent;
  }

  private void sendWithFeedback(Server type, Packet packet) {
    var sent = send(type, packet, false);
    assertEquals(2, sent.size());
    assertSame(packet, sent.get(0));
    assertEquals(user.protocolVersion() < VER_1_17 ? Server.TRANSACTION_OUT : Server.PING, sent.get(1).type());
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
    Entity entity = new Entity(id, new EntityTypeData("Horse", HitboxSize.of(1.4F, 1.6F), 1, true, 0), false);
    entity.setPosition(0, 64, 0);
    user.meta().connection().enterEntity(entity);
    return entity;
  }
}

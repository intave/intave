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

import ac.intave.samples.event.EntityEquipmentEvent;
import ac.intave.samples.event.EntityEquipmentEvent.Slot;
import ac.intave.samples.event.EntityMoveEvent;
import ac.intave.samples.event.EntityRemoveEvent;
import ac.intave.samples.event.EntityShieldBlockingEvent;
import ac.intave.samples.event.EntitySizeChangeEvent;
import ac.intave.samples.event.EntitySpawnEvent;
import ac.intave.samples.event.EntitySwingEvent;
import ac.intave.samples.event.Event;
import ac.intave.samples.event.EventSink;
import ac.intave.samples.share.Hand;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.entity.type.EntityMetadataRegistry;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.item.ItemComponentValue;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.debug.DebugBoxRenderer;
import de.jpx3.intave.module.dispatch.AttackDispatcher;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.nayoro.LiveEnvironment;
import de.jpx3.intave.module.nayoro.Nayoro;
import de.jpx3.intave.module.nayoro.SampleTypes;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.EntityMetadataPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityAttributesPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityInteraction;
import de.jpx3.intave.packet.contract.mutable.MutableEntityMetadataPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityPositionUpdate;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.event.PacketSubscription;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.entity.EntityLookWirePacket;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.packet.wire.entity.EntityStatusWirePacket;
import de.jpx3.intave.packet.wire.entity.MountEntityWirePacket;
import de.jpx3.intave.packet.wire.entity.SwingAnimationWirePacket;
import de.jpx3.intave.player.attribute.Attribute;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.share.EntityUseAction;
import de.jpx3.intave.share.HitboxSize;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserLocal;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.bukkit.Location;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.function.Consumer;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.packet.CancellationPolicy.AUTOMATIC;
import static de.jpx3.intave.packet.ListenerPriority.LATER;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.ATTACK_ENTITY;
import static de.jpx3.intave.packet.contract.PacketType.Client.USE_ENTITY;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_11;
import static org.junit.jupiter.api.Assertions.*;

final class EntityDestroyFeedbackTest {
  private final Queue<Runnable> scheduled = new ArrayDeque<>();
  private NativeFeedbackTestSupport feedback;
  private EntityTracker tracker;
  private Field executorField;
  private Executor previousExecutor;

  @BeforeEach
  void setup() throws Exception {
    feedback = new NativeFeedbackTestSupport();
    executorField = Synchronizer.class.getDeclaredField("synchronizationExecutor");
    executorField.setAccessible(true);
    previousExecutor = (Executor) executorField.get(null);
    executorField.set(null, (Executor) scheduled::add);
    tracker = new EntityTracker();
    feedback.linker.linkSubscriptionsIn(tracker);
  }

  @AfterEach
  void tearDown() throws Exception {
    executorField.set(null, previousExecutor);
    feedback.close();
  }

  @Test
  void recordsCrystalPacketsWithoutWaitingForCoverageOrFeedback() throws Exception {
    try (Client client = new Client(776)) {
      Queue<Event> samples = client.recordEvents();
      Packet cancelled = client.spawnPacket(10, "EndCrystal");
      PacketEventBus.dispatch(new PacketSendEvent(client.user, cancelled, true));
      assertTrue(samples.isEmpty());

      Entity crystal = client.spawn(10, "EndCrystal");
      assertFalse(crystal.tracingEnabled());
      var spawn = assertInstanceOf(EntitySpawnEvent.class, samples.remove());
      assertEquals(10, spawn.id());
      assertEquals("EndCrystal", spawn.name());
      assertEquals(Boolean.FALSE, spawn.initialSnapshot());
      assertEquals(-0.5, spawn.position().x());
      assertEquals(64, spawn.position().y());
      assertEquals(3, spawn.position().z());

      client.destroy(true, 10);
      assertTrue(samples.isEmpty());
      client.destroy(false, 37, 10, 10);
      assertEquals(10, assertInstanceOf(EntityRemoveEvent.class, samples.remove()).id());
      assertSame(crystal, client.user.meta().connection().clientEntityById(10));
      NativeFeedbackTestSupport.acknowledgeNextFeedback(client.user);
      assertNull(client.user.meta().connection().clientEntityById(10));
      assertTrue(samples.isEmpty());
    }
  }

  @Test
  void delayedRemovalOfATracedPlayerDoesNotRemoveItsCrystalReplacement() throws Exception {
    try (Client client = new Client(776)) {
      Queue<Event> samples = client.recordEvents();
      var connection = client.user.meta().connection();
      Entity player = client.spawn(10, "Player");
      connection.tracedEntities().add(player);
      var reply = NativeFeedbackTestSupport.queueAcknowledgement(client.user,
        () -> assertSame(player, connection.clientEntityById(10)));
      Entity crystal = client.spawn(10, "EndCrystal");
      assertEquals("EndCrystal", assertInstanceOf(EntitySpawnEvent.class, samples.remove()).name());
      assertSame(player, connection.clientEntityById(10));

      PacketEventBus.dispatch(reply);
      assertSame(crystal, connection.clientEntityById(10));
      assertTrue(samples.isEmpty());
      client.destroy(false, 10);
      assertEquals(10, assertInstanceOf(EntityRemoveEvent.class, samples.remove()).id());
    }
  }

  @Test
  void replacementEndsThePreviousCrystalLifetimeInOrder() throws Exception {
    try (Client client = new Client(776)) {
      Queue<Event> samples = client.recordEvents();
      client.spawn(10, "EndCrystal");
      client.spawn(10, "EndCrystal");
      client.spawn(10, "Player");
      for (int i = 0; i < 2; i++) {
        assertEquals(10, assertInstanceOf(EntitySpawnEvent.class, samples.remove()).id());
        assertEquals(10, assertInstanceOf(EntityRemoveEvent.class, samples.remove()).id());
      }
      assertTrue(samples.isEmpty());
    }
  }

  @Test
  void movementBeforeSpawnIsIgnoredUntilTheEntitySpawns() throws Exception {
    for (int protocol : new int[]{47, 776}) {
      try (Client client = new Client(protocol)) {
        Server type = protocol == 47 ? Server.ENTITY_TELEPORT : Server.ENTITY_POSITION_SYNC;
        client.write(type, client.position(type, 34, 10));
        client.write(Server.REL_ENTITY_MOVE, roundTrip(CLIENTBOUND, Server.REL_ENTITY_MOVE, protocol, out -> {
          VARINT.encode(out, 34);
          if (protocol == 47) {
            out.writeByte(32).writeZero(2);
          } else {
            out.writeShort(4096).writeZero(4);
          }
          out.writeBoolean(false);
        }));
        assertTrue(scheduled.isEmpty());
        assertNull(client.user.meta().connection().clientEntityById(34));
        assertNull(client.channel.readOutbound());

        Entity spawned = client.spawn(34, "Player");
        client.write(type, client.position(type, 34, 12));
        assertEquals(12, spawned.immediateServerPosition.getX());
      }
    }
  }

  @Test
  void updatesForAnUnknownIdDoNotCarryOverToItsSpawn() throws Exception {
    try (Client client = new Client(776)) {
      client.write(Server.ENTITY_TELEPORT, client.position(Server.ENTITY_TELEPORT, 34, 9));
      var metadata = client.metadata(34);
      metadata.setPose(Pose.SWIMMING);
      client.write(Server.ENTITY_METADATA, metadata);
      var scale = (MutableEntityAttributesPacket) WirePackets.createPlayPacket(Server.UPDATE_ATTRIBUTES, 776);
      scale.setEntityId(34);
      scale.setAttributes(Collections.singletonList(
        Attribute.newBuilder().withAttributeKey("scale").withBaseValue(2).build()));
      client.write(Server.UPDATE_ATTRIBUTES, scale);
      assertTrue(scheduled.isEmpty());
      assertNull(client.user.meta().connection().clientEntityById(34));

      Entity spawned = client.spawn(34, "Player");
      assertTrue(spawned.metadataSnapshot().isEmpty());
      assertEquals(1.8F, spawned.typeData().size().height());
      assertEquals(1.0F, spawned.interactionScale());
    }
  }

  @Test
  void lateTeleportsCannotRecreateADestroyedEntity() throws Exception {
    try (Client client = new Client(47)) {
      var connection = client.user.meta().connection();
      Entity original = client.spawn(34, "Player");
      client.destroy(false, 34);
      assertNull(connection.serverEntityById(34));
      assertSame(original, connection.clientEntityById(34));
      client.write(Server.ENTITY_TELEPORT, client.position(Server.ENTITY_TELEPORT, 34, 10));
      assertEquals(-0.5, original.immediateServerPosition.getX());
      NativeFeedbackTestSupport.acknowledgeNextFeedback(client.user);
      assertNull(connection.clientEntityById(34));

      client.write(Server.ENTITY_TELEPORT, client.position(Server.ENTITY_TELEPORT, 34, 20));
      assertTrue(scheduled.isEmpty());
      assertNull(connection.clientEntityById(34));
    }
  }

  @Test
  void boatCollisionsFollowOnlyTheViewersCurrentSpawn() throws Exception {
    try (Client viewer = new Client(771); Client other = new Client(771)) {
      var movement = viewer.user.meta().movement();
      movement.setVerifiedLastPosition(new Position(0, 64, 0), "Test");
      other.user.meta().movement().setVerifiedLastPosition(new Position(0, 64, 0), "Test");
      viewer.write(Server.ENTITY_POSITION_SYNC, viewer.position(Server.ENTITY_POSITION_SYNC, 10, 0));
      assertFalse(movement.collidedWithEntity());
      Entity boat = viewer.trackType(10, "oak_boat", false);
      boat.setPosition(1, 64, 0);
      assertTrue(movement.collidedWithEntity());
      assertFalse(other.user.meta().movement().collidedWithEntity());
      viewer.write(Server.ENTITY_TELEPORT, viewer.position(Server.ENTITY_TELEPORT, 10, 100));
      assertFalse(movement.collidedWithEntity());
      viewer.write(Server.ENTITY_TELEPORT, viewer.position(Server.ENTITY_TELEPORT, 10, 0));
      assertTrue(movement.collidedWithEntity());
      viewer.trackType(10, "sheep", true);
      assertFalse(movement.collidedWithEntity());
      viewer.trackType(10, "bamboo_chest_raft", false).setPosition(0, 64, 0);
      assertTrue(movement.collidedWithEntity());
      viewer.destroy(false, 10);
      assertTrue(movement.collidedWithEntity());
      NativeFeedbackTestSupport.acknowledgeNextFeedback(viewer.user);
      assertFalse(movement.collidedWithEntity());
    }
  }

  @Test
  void happyGhastSurfaceUsesTheTrackedHitboxAndAge() throws Exception {
    try (Client client = new Client(771)) {
      Entity ghast = client.trackType(10, "happy_ghast", true);
      ghast.setPosition(8, 90, 8);
      var movement = client.user.meta().movement();
      for (double[] offset : new double[][]{
        {0, 0, 0}, {1.9, 0, 1.9}, {-1.9, 0, -1.9}, {-1.9, 0, 1.9}, {1.9, 0, -1.9}, {0, 1.25, 0}
      }) {
        movement.setVerifiedLastPosition(new Position(8 + offset[0], 94 + offset[1], 8 + offset[2]), "Test");
        assertTrue(movement.collidedWithEntity());
        assertTrue(movement.immutableCopy().collidedWithEntity());
      }
      movement.setVerifiedLastPosition(new Position(8, 93.99, 8), "Test");
      assertFalse(movement.collidedWithEntity());
      movement.setVerifiedLastPosition(new Position(12, 94, 8), "Test");
      assertFalse(movement.collidedWithEntity());
      movement.setVerifiedLastPosition(new Position(8, 94, 8), "Test");
      var age = client.metadata(10);
      age.setBaby(ghast.typeData(), true);
      client.write(Server.ENTITY_METADATA, age);
      assertFalse(movement.collidedWithEntity());
      age.setBaby(ghast.typeData(), false);
      client.write(Server.ENTITY_METADATA, age);
      assertTrue(movement.collidedWithEntity());
      client.destroy(false, 10);
      assertTrue(movement.collidedWithEntity());
      NativeFeedbackTestSupport.acknowledgeNextFeedback(client.user);
      assertFalse(movement.collidedWithEntity());
    }
  }

  @Test
  void traceSelectionUsesTheViewersPacketPosition() throws Exception {
    try (Client client = new Client(776)) {
      Entity distant = client.trackType(10, "sheep", true);
      distant.setPosition(0, 64, 0);
      Entity nearby = client.trackType(11, "sheep", true);
      nearby.setPosition(100, 64, 0);
      client.user.meta().movement().setPosition(101, 64, 0);
      var selector = new PeriodicEntityCoverageSelector(20, 16, 8, 1);
      selector.selectEntitiesToTraceFor(client.user);
      assertTrue(nearby.tracingEnabled());
      assertFalse(distant.tracingEnabled());
    }
  }

  @Test
  void movementMarksLegacyTicksAndTickEndMarksModernTicksBeforeTranslation() throws Exception {
    MinecraftVersion.setCurrent(new MinecraftVersion(1, 8, 8));
    for (int protocol : new int[]{47, 767, 768, 777}) {
      try (Client client = new Client(protocol)) {
        Entity entity = client.track(12, "Boat");
        var movement = client.user.meta().movement();
        movement.setPast(TELEPORT, 5);
        int expected = 0;
        for (PacketType.Client packet : new PacketType.Client[]{
          PacketType.Client.FLYING, PacketType.Client.POSITION, PacketType.Client.POSITION_LOOK
        }) {
          client.receive(packet);
          if (protocol < 768) expected++;
          assertEquals(expected, entity.ticksAlive);
        }

        movement.setVehicle(entity);
        entity.setPosition(1, 64, 3);
        client.receive(PacketType.Client.LOOK);
        if (protocol < 768) expected++;
        client.receive(PacketType.Client.PLAYER_INPUT);
        if (protocol != 47) client.receive(PacketType.Client.VEHICLE_MOVE);
        assertEquals(expected, entity.ticksAlive);
        if (protocol >= 768) {
          client.receive(PacketType.Client.CLIENT_TICK_END);
          assertEquals(++expected, entity.ticksAlive);
          // An idle tick has no preceding movement packet.
          client.receive(PacketType.Client.CLIENT_TICK_END);
          assertEquals(++expected, entity.ticksAlive);
        }
        assertEquals(64d, movement.verifiedLastPositionY);
      }
    }
  }

  @Test
  void movementUsesTeleportStateAtArrival() throws Exception {
    try (Client client = new Client(47)) {
      Entity entity = client.track(12, "Player");
      var movement = client.user.meta().movement();
      movement.setPast(TELEPORT, 5);
      client.channel.pipeline().addAfter("via-decoder", "confirm-teleport", new ChannelInboundHandlerAdapter() {
        @Override
        public void channelRead(ChannelHandlerContext context, Object message) {
          movement.activeTick(TELEPORT);
          context.fireChannelRead(message);
        }
      });
      client.receive(PacketType.Client.POSITION_LOOK);
      assertEquals(1, entity.ticksAlive);
      client.channel.pipeline().remove("confirm-teleport");
      client.receive(PacketType.Client.POSITION);
      assertEquals(1, entity.ticksAlive);
      movement.inactiveTick(TELEPORT);
      client.receive(PacketType.Client.POSITION);
      assertEquals(2, entity.ticksAlive);
    }
  }

  @Test
  void clientTickAdvancesBeforeALaterListenerCancelsThePacket() throws Exception {
    for (int protocol : new int[]{47, 768}) {
      try (Client client = new Client(protocol)) {
        Entity entity = client.track(12, "Player");
        client.user.meta().movement().setPast(TELEPORT, 5);
        PacketType.Client type = protocol == 47 ? PacketType.Client.POSITION_LOOK : PacketType.Client.CLIENT_TICK_END;
        PacketSubscription cancel = PacketSubscription.mutable(LATER, AUTOMATIC, (event, cancellation) -> {
          assertEquals(1, entity.ticksAlive);
          cancellation.setCancelled(true);
        });
        PacketEventBus.addListener(cancel, type);
        try {
          assertFalse(client.channel.writeInbound(client.inboundPacket(type)));
          assertEquals(1, entity.ticksAlive);
          assertNull(client.channel.readInbound());
        } finally {
          PacketEventBus.removeListener(cancel);
        }
      }
    }
  }

  @Test
  void spawnsShareTheLastTransactionAndOutboundUpdatesTargetTheReplacement() throws Exception {
    feedback.linker.linkSubscriptionsIn(new AttackDispatcher());
    for (int protocol : new int[]{47, 776}) {
      try (Client client = new Client(protocol)) {
        var connection = client.user.meta().connection();
        Entity original = client.spawn(10, "Player");
        var reply = NativeFeedbackTestSupport.queueAcknowledgement(client.user,
          () -> assertSame(original, connection.clientEntityById(10)));
        Entity replacement = client.spawn(10, "Player");
        Entity other = client.spawn(11, "Player");
        assertSame(original, connection.clientEntityById(10));
        assertNull(connection.clientEntityById(11));
        assertSame(replacement, connection.serverEntityById(10));
        var packet = client.metadata(10);
        packet.setHealth(7f);
        client.write(Server.ENTITY_METADATA, packet);
        assertEquals(7f, replacement.health);
        assertNotEquals(7f, original.health);
        assertFalse(client.interact(10, true));
        assertSame(original, client.user.meta().attack().lastAttackedEntity());
        assertEquals(1, connection.feedbackQueue().size());
        assertNull(client.channel.readOutbound());
        PacketEventBus.dispatch(reply);
        assertSame(replacement, connection.clientEntityById(10));
        assertSame(other, connection.clientEntityById(11));
        assertNull(client.user.meta().attack().lastAttackedEntity());
        assertFalse(client.interact(10, true));
        assertSame(replacement, client.user.meta().attack().lastAttackedEntity());
        assertEquals(0, connection.feedbackQueue().size());
      }
    }
  }

  @Test
  void interveningFeedbackSeparatesDestroyAndRespawnWithoutAnotherTransaction() throws Exception {
    try (Client client = new Client(776)) {
      var connection = client.user.meta().connection();
      Entity original = client.spawn(10, "Player");
      client.destroy(false, 10);
      var reply = NativeFeedbackTestSupport.queueAcknowledgement(client.user,
        () -> assertNull(connection.clientEntityById(10)));
      Entity replacement = client.spawn(10, "Player");
      assertSame(original, connection.clientEntityById(10));
      assertSame(replacement, connection.serverEntityById(10));
      assertNull(client.channel.readOutbound());
      assertEquals(1, connection.feedbackQueue().size());
      PacketEventBus.dispatch(reply);
      assertSame(replacement, connection.clientEntityById(10));
      assertEquals(0, connection.feedbackQueue().size());
    }
  }

  @Test
  void anEarlierBatchCannotClearALaterDestroyOrALivingReplacement() throws Exception {
    for (int protocol : new int[]{47, 756, 776}) {
      try (Client client = new Client(protocol)) {
        var connection = client.user.meta().connection();
        Entity first = client.spawn(10, "Player");
        Entity second = client.spawn(11, "Player");
        Entity third = client.spawn(12, "Player");
        client.destroy(false, 10, 11, 12);
        assertNull(connection.serverEntityById(10));
        assertNull(client.channel.readOutbound());

        var reply = client.respawnPlayer(10);
        Entity transientPlayer = connection.serverEntityById(10);
        Entity replacement = client.spawn(12, "Player");
        client.destroy(false, 10);
        assertNull(connection.serverEntityById(10));
        assertSame(replacement, connection.serverEntityById(12));
        assertSame(first, connection.clientEntityById(10));
        assertSame(second, connection.clientEntityById(11));
        assertSame(third, connection.clientEntityById(12));
        assertEquals(1, connection.feedbackQueue().size());
        assertNull(client.channel.readOutbound());

        PacketEventBus.dispatch(reply);
        assertSame(transientPlayer, connection.clientEntityById(10));
        assertNull(connection.clientEntityById(11));
        assertSame(replacement, connection.clientEntityById(12));
        NativeFeedbackTestSupport.acknowledgeNextFeedback(client.user);
        assertNull(connection.clientEntityById(10));
        assertSame(replacement, connection.clientEntityById(12));
        assertTrue(scheduled.isEmpty());
        assertEquals(0, connection.feedbackQueue().size());
      }
    }
  }

  @Test
  void pendingMountAppliesToOriginalBoatBeforeAReplacementEjectsItsRiders() throws Exception {
    try (Client client = new Client(776)) {
      var connection = client.user.meta().connection();
      Entity boat = client.trackType(10, "oak_boat", false);
      Entity rider = client.track(11, "Player");
      int viewer = client.user.entityId();
      client.write(Server.MOUNT, new MountEntityWirePacket(10, new int[]{viewer, 11}));
      var mountReply = client.readAcknowledgement();
      var spawnReply = NativeFeedbackTestSupport.queueAcknowledgement(client.user, () -> {});
      Entity replacement = client.spawn(10, "Player");
      assertSame(replacement, connection.serverEntityById(10));
      PacketEventBus.dispatch(mountReply);
      assertSame(boat, client.user.meta().movement().vehicle());
      assertSame(boat, rider.vehicle());
      client.user.meta().attack().setLastAttackedEntityID(10);
      assertSame(boat, client.user.meta().attack().lastAttackedEntity());
      PacketEventBus.dispatch(spawnReply);
      assertSame(replacement, connection.clientEntityById(10));
      assertNull(client.user.meta().movement().vehicle());
      assertNull(client.user.meta().attack().lastAttackedEntity());
      assertNull(rider.vehicle());
      assertTrue(boat.passengers().isEmpty());
      assertTrue(connection.sittingOn(10).isEmpty());
      assertNull(connection.vehicleOf(viewer));
      assertTrue(scheduled.isEmpty());
    }
  }

  @Test
  void secondBoatRiderJoiningAndLeavingKeepsDriverMovement() throws Exception {
    try (Client client = new Client(VER_1_21_11)) {
      Entity boat = client.trackType(10, "oak_boat", false);
      client.track(11, "Player");
      int driver = client.user.entityId();
      var movement = client.user.meta().movement();
      movement.setPast(TELEPORT, 5);
      client.write(Server.MOUNT, new MountEntityWirePacket(10, new int[]{driver}));
      client.acknowledge();
      movement.setPosition(6, 64, 0);
      movement.setVerifiedLastPosition(movement.position(), "Driver movement");
      for (int[] riders : new int[][]{{driver, 11}, {driver}}) {
        client.write(Server.MOUNT, new MountEntityWirePacket(10, riders));
        client.acknowledge();
        client.receive(PacketType.Client.CLIENT_TICK_END);
        assertSame(boat, movement.vehicle());
        assertEquals(6, movement.verifiedLastPositionX());
        assertTrue(scheduled.isEmpty(), "Changing the other seat must not teleport the driver");
      }
    }
  }

  @Test
  void secondBoatRiderTakesOverAtTheCurrentBoatPosition() throws Exception {
    try (Client client = new Client(VER_1_21_11)) {
      Entity boat = client.trackType(10, "oak_boat", false);
      client.track(11, "Player");
      int rider = client.user.entityId();
      var movement = client.user.meta().movement();
      movement.setPast(TELEPORT, 5);
      client.write(Server.MOUNT, new MountEntityWirePacket(10, new int[]{11, rider}));
      client.acknowledge();
      // Only the driver sends VEHICLE_MOVE. Travel beyond the 50-block movement limit.
      for (int x = 1; x <= 60; x++) {
        client.write(Server.ENTITY_POSITION_SYNC, client.position(Server.ENTITY_POSITION_SYNC, 10, x));
        client.receive(PacketType.Client.LOOK);
        client.receive(PacketType.Client.CLIENT_TICK_END);
      }
      client.write(Server.MOUNT, new MountEntityWirePacket(10, new int[]{rider}));
      client.acknowledge();
      assertSame(boat, movement.vehicle());
      assertEquals(60, boat.position.posX);
      assertEquals(60, movement.verifiedLastPositionX());
      assertEquals(60, movement.positionX);
      assertTrue(scheduled.isEmpty());
    }
  }

  @Test
  void swappingBoatSeatsChangesWhichRiderFollowsTheBoat() throws Exception {
    try (Client client = new Client(VER_1_21_11)) {
      client.trackType(10, "oak_boat", false);
      client.track(11, "Player");
      int rider = client.user.entityId();
      var movement = client.user.meta().movement();
      movement.setPast(TELEPORT, 5);
      client.write(Server.MOUNT, new MountEntityWirePacket(10, new int[]{rider, 11}));
      client.acknowledge();
      client.write(Server.MOUNT, new MountEntityWirePacket(10, new int[]{11, rider}));
      client.acknowledge();
      client.write(Server.ENTITY_POSITION_SYNC, client.position(Server.ENTITY_POSITION_SYNC, 10, 4));
      client.receive(PacketType.Client.CLIENT_TICK_END);
      assertEquals(4, movement.verifiedLastPositionX());

      client.write(Server.MOUNT, new MountEntityWirePacket(10, new int[]{rider, 11}));
      client.acknowledge();
      client.write(Server.ENTITY_POSITION_SYNC, client.position(Server.ENTITY_POSITION_SYNC, 10, 8));
      client.receive(PacketType.Client.CLIENT_TICK_END);
      assertEquals(4, movement.verifiedLastPositionX());
    }
  }

  @Test
  void destroyingVehicleOnLegacyServerDetachesModernPassengers() throws Exception {
    feedback.linker.removeSubscriptionsOf(tracker);
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    feedback.linker.linkSubscriptionsIn(new EntityTracker());
    try (Client client = new Client(107)) {
      var connection = client.user.meta().connection();
      Entity vehicle = client.track(10, "Horse");
      Entity passenger = client.track(11, "Pig");
      int playerId = client.user.entityId();
      client.write(Server.MOUNT, new MountEntityWirePacket(10, new int[]{11, playerId}));
      client.acknowledge();
      client.destroy(true, 10);
      assertSame(vehicle, passenger.vehicle());
      assertSame(vehicle, client.user.meta().movement().vehicle());

      client.destroy(false, 10);
      assertSame(vehicle, passenger.vehicle());
      NativeFeedbackTestSupport.acknowledgeNextFeedback(client.user);
      assertNull(passenger.vehicle());
      assertFalse(client.user.meta().movement().isInVehicle());
      assertTrue(vehicle.passengers().isEmpty());
      assertTrue(connection.sittingOn(10).isEmpty());
      assertNull(connection.vehicleOf(11));
      assertNull(connection.vehicleOf(playerId));
    }
  }

  @Test
  void destroyingLegacyVehicleOnModernServerClearsBothMountRelationships() throws Exception {
    try (Client client = new Client(47)) {
      var connection = client.user.meta().connection();
      Entity root = client.track(10, "Horse");
      Entity vehicle = client.track(11, "Pig");
      Entity rider = client.track(12, "Player");
      client.write(Server.ATTACH_ENTITY, roundTrip(CLIENTBOUND, Server.ATTACH_ENTITY, 47,
        out -> out.writeInt(11).writeInt(10).writeByte(0)));
      client.acknowledge();
      client.write(Server.ATTACH_ENTITY, roundTrip(CLIENTBOUND, Server.ATTACH_ENTITY, 47,
        out -> out.writeInt(12).writeInt(11).writeByte(0)));
      client.acknowledge();
      assertSame(root, vehicle.vehicle());
      assertSame(vehicle, rider.vehicle());

      client.destroy(false, 11);
      assertSame(vehicle, rider.vehicle());
      NativeFeedbackTestSupport.acknowledgeNextFeedback(client.user);
      assertNull(rider.vehicle());
      assertNull(vehicle.vehicle());
      assertTrue(vehicle.passengers().isEmpty());
      assertTrue(root.passengers().isEmpty());
      assertNull(connection.vehicleOf(12));
      assertNull(connection.vehicleOf(11));
      assertTrue(connection.sittingOn(10).isEmpty());
      assertTrue(connection.sittingOn(11).isEmpty());
    }
  }

  @Test
  void interactionsAndDestructionAffectOnlyTheAddressedEntity() throws Exception {
    int targetId = 300;
    int otherId = 42;
    for (int protocol : new int[]{47, 776}) {
      try (Client client = new Client(protocol)) {
        Entity target = client.spawn(targetId, "Player");
        Entity other = client.spawn(otherId, "Player");
        var connection = client.user.meta().connection();

        PacketType.Client attack = protocol == 47 ? USE_ENTITY : ATTACK_ENTITY;
        byte[] attackData = protocol == 47 ? new byte[]{1} : new byte[0];
        assertEquals(otherId, client.useEntity(attack, otherId, attackData));
        assertEquals(targetId, client.useEntity(attack, targetId, attackData));

        byte[] interaction = protocol == 47 ? new byte[]{0} : new byte[]{1, 0, 1}; // Off hand, zero hit vector, secondary
        assertEquals(otherId, client.useEntity(USE_ENTITY, otherId, interaction));

        client.destroy(false, targetId);
        assertNull(connection.serverEntityById(targetId));
        assertSame(target, connection.clientEntityById(targetId));
        assertSame(other, connection.clientEntityById(otherId));
        assertNull(client.channel.readOutbound());
        NativeFeedbackTestSupport.acknowledgeNextFeedback(client.user);
        assertNull(connection.clientEntityById(targetId));
        assertSame(other, connection.clientEntityById(otherId));
        assertTrue(scheduled.isEmpty());
      }
    }
  }

  @Test
  void detachedFireworksShareOneNativeAckAfterTheDestroyWrite() throws Exception {
    try (Client client = new Client(776)) {
      var movement = client.user.meta().movement();
      for (int id : new int[]{20, 21}) {
        client.spawn(id, "FireworkRocket");
        movement.beginFireworkRocketAttachment(id);
        movement.confirmFireworkRocketAttachment(id);
      }
      client.destroy(false, 20, 21);
      assertEquals(2, movement.activeFireworkRockets());
      client.acknowledge();
      assertEquals(0, movement.activeFireworkRockets());
      assertNull(client.channel.readOutbound());
      assertTrue(scheduled.isEmpty());
    }
  }

  @Test
  void cancelledAndEmptyDestroysCreateNoFeedback() throws Exception {
    try (Client client = new Client(47)) {
      Entity live = client.spawn(30, "Player");
      var connection = client.user.meta().connection();
      client.destroy(true, 30);
      client.destroy(false);
      assertSame(live, connection.clientEntityById(30));
      assertTrue(scheduled.isEmpty());
      assertNull(client.channel.readOutbound());
    }
  }

  @Test
  void untracedOrUnsynchronizedEntitiesApplyDeathStatusImmediately() throws Exception {
    try (Client client = new Client(47)) {
      Entity untraced = client.spawn(10, "Player");
      Entity unsynchronized = client.spawn(11, "Player");
      untraced.health = unsynchronized.health = 16f;
      unsynchronized.setResponseTracingEnabled(true);
      unsynchronized.clientSynchronized = false;

      for (Entity entity : new Entity[]{untraced, unsynchronized}) {
        client.write(Server.ENTITY_STATUS, new EntityStatusWirePacket(entity.entityId(), (byte) 3));
        assertTrue(entity.fakeDead);
        assertEquals(0f, entity.health);
        assertEquals(0, entity.pendingFeedbackPackets());
        assertNull(client.channel.readOutbound());
      }
    }
  }

  @Test
  void skippedStatusesDoNotChangeEntitiesOrQueueFeedback() throws Exception {
    try (Client client = new Client(776)) {
      Entity live = client.spawn(10, "Player");
      live.health = 16f;
      live.setResponseTracingEnabled(true);
      var death = new EntityStatusWirePacket(10, (byte) 3);
      var cancelled = new PacketSendEvent(client.user, death, true);
      assertTrue(PacketEventBus.dispatch(cancelled).isEmpty());
      client.writeSilently(Server.ENTITY_STATUS, death);
      client.write(Server.ENTITY_STATUS, new EntityStatusWirePacket(10, (byte) 2));
      client.write(Server.ENTITY_STATUS, new EntityStatusWirePacket(11, (byte) 3));
      assertEquals(0, live.pendingFeedbackPackets());
      assertEquals(16f, live.health);
      assertFalse(live.fakeDead);

      client.destroy(false, 10);
      assertSame(live, client.user.meta().connection().clientEntityById(10));
      client.write(Server.ENTITY_STATUS, death);
      assertFalse(live.fakeDead);
      assertNull(client.channel.readOutbound());
      assertEquals(0, client.user.meta().connection().feedbackQueue().size());
    }
  }

  @Test
  void legacyMobSpawnAppliesInlineSizeAndHonoursCancellation() throws Exception {
    try (Client client = new Client(47)) {
      var connection = client.user.meta().connection();
      Packet baby = roundTrip(CLIENTBOUND, Server.SPAWN_ENTITY_LIVING, 47, out -> {
        VARINT.encode(out, 33);
        out.writeByte(54).writeZero(12 + 9).writeByte(12).writeByte(1).writeByte(127);
      });
      var cancelled = new PacketSendEvent(client.user, baby, true);
      assertTrue(PacketEventBus.dispatch(cancelled).isEmpty());
      assertNull(connection.clientEntityById(33));
      client.write(Server.SPAWN_ENTITY_LIVING, baby);
      assertEquals(1.95F / 2, connection.clientEntityById(33).typeData().size().height());
      assertTrue(connection.clientEntityById(33).describeMetadata().contains("#12 baby (byte) = 1"));
      assertTrue(scheduled.isEmpty());
      assertNull(client.channel.readOutbound());
    }
  }

  @Test
  void inspectionMergesForwardedMetadataInWireOrderForEachViewerAndSpawn() throws Exception {
    try (Client first = new Client(776); Client other = new Client(776)) {
      Entity target = first.spawn(10, "Player");
      Entity separate = other.spawn(10, "Player");
      Packet update = roundTrip(CLIENTBOUND, Server.ENTITY_METADATA, 776, out -> {
        VARINT.encode(out, 10);
        out.writeByte(22).writeByte(1).writeByte(23);
        out.writeByte(18).writeByte(1).writeByte(7);
        out.writeByte(0).writeByte(0).writeByte(8);
        out.writeByte(22).writeByte(1).writeByte(41);
        out.writeByte(255);
      });
      first.write(Server.ENTITY_METADATA, update);
      var health = first.metadata(10);
      health.setHealth(12.5f);
      first.write(Server.ENTITY_METADATA, health);
      String snapshot = "Metadata (4)\n#0 flags (byte) = 8 [sprinting]\n#9 health (float) = 12.5\n#18 score (int) = 7\n#22 int = 41";
      assertEquals(snapshot, target.describeMetadata());
      health.setHealth(3f);
      assertTrue(PacketEventBus.dispatch(new PacketSendEvent(first.user, health, true)).isEmpty());
      assertEquals(snapshot, target.describeMetadata());
      assertTrue(separate.metadataSnapshot().isEmpty());
      first.destroy(false, 10);
      PacketEventBus.dispatch(first.respawnPlayer(10));
      assertTrue(first.user.meta().connection().clientEntityById(10).metadataSnapshot().isEmpty());
    }
  }

  @Test
  void healthWaitsForTheNativeAckOnlyWhenTracedAndSynchronized() throws Exception {
    for (int protocol : new int[]{47, 776}) {
      try (Client client = new Client(protocol)) {
        Entity target = client.spawn(10, "Player");
        var packet = client.metadata(10);
        packet.setHealth(18f);
        client.write(Server.ENTITY_METADATA, packet);
        assertEquals(18f, target.health);
        assertNull(client.channel.readOutbound());

        target.setResponseTracingEnabled(true);
        packet.setHealth(5f);
        client.write(Server.ENTITY_METADATA, packet);
        assertEquals(18f, target.health);
        assertEquals(1, target.pendingFeedbackPackets());
        client.acknowledge();
        assertEquals(5f, target.health);
        assertEquals(0, target.pendingFeedbackPackets());

        target.clientSynchronized = false;
        packet.setHealth(4f);
        client.write(Server.ENTITY_METADATA, packet);
        assertEquals(4f, target.health);
        assertNull(client.channel.readOutbound());
      }
    }
  }

  @Test
  void skippedMetadataCannotScheduleDimensionsOrHealthFeedback() throws Exception {
    try (Client client = new Client(47)) {
      Entity target = client.spawn(10, "Player");
      target.setResponseTracingEnabled(true);
      var packet = client.metadata(10);
      packet.setHealth(5f);
      var cancelled = new PacketSendEvent(client.user, packet, true);
      assertTrue(PacketEventBus.dispatch(cancelled).isEmpty());
      client.writeSilently(Server.ENTITY_METADATA, packet);
      client.destroy(false, 10);
      client.write(Server.ENTITY_METADATA, packet);
      packet.setEntityId(11);
      client.write(Server.ENTITY_METADATA, packet);
      client.track(11, "Player").setTypeData(null);
      client.write(Server.ENTITY_METADATA, packet);

      int selfId = client.user.entityId();
      Entity self = client.track(selfId, "Player");
      packet.setEntityId(selfId);
      client.write(Server.ENTITY_METADATA, packet);
      assertEquals(0f, self.health);
      assertEquals(0f, target.health);
      assertEquals(0, target.pendingFeedbackPackets());
      assertTrue(scheduled.isEmpty());
      assertNull(client.channel.readOutbound());
    }
  }

  @Test
  void sheepDimensionsFollowAgeMetadataAcrossProtocols() throws Exception {
    for (int protocol : EntityMetadataRegistry.supportedProtocolVersions()) {
      try (Client client = new Client(protocol)) {
        Entity sheep = client.trackType(10, "sheep", true);
        String version = "Protocol " + protocol;
        assertTrue(sheep.typeData().isLivingEntity(), version);
        assertEquals(0.9F, sheep.typeData().size().width(), 0.01F, version);
        assertEquals(1.3F, sheep.typeData().size().height(), 0.01F, version);
        var metadata = client.metadata(10);
        metadata.setBaby(sheep.typeData(), true);
        client.write(Server.ENTITY_METADATA, metadata);
        assertEquals(0.65F, sheep.typeData().size().height(), 0.01F, version);
        metadata.setBaby(sheep.typeData(), false);
        client.write(Server.ENTITY_METADATA, metadata);
        assertEquals(1.3F, sheep.typeData().size().height(), 0.01F, version);
      }
    }
  }

  @Test
  void ageUpdatesUseTheSpawnSizeAndSurviveUnrelatedDeltas() throws Exception {
    try (Client client = new Client(47)) {
      Entity entity = client.track(10, "Cow");
      var metadata = client.metadata(10);
      metadata.setBaby(entity.typeData(), true);
      client.write(Server.ENTITY_METADATA, metadata);
      assertEquals(1f, entity.boundingBox().height());
      client.write(Server.ENTITY_METADATA, metadata);
      client.write(Server.ENTITY_METADATA, client.metadata(10));
      assertEquals(1f, entity.boundingBox().height());
      metadata.setBaby(entity.typeData(), false);
      client.write(Server.ENTITY_METADATA, metadata);
      assertEquals(2f, entity.boundingBox().height());
      assertTrue(scheduled.isEmpty());
    }
  }

  @Test
  void poseAgeAndScaleComposeAcrossPacketsAndRespawns() throws Exception {
    try (Client client = new Client(776)) {
      Entity zombie = client.trackType(10, "zombie", true);
      var scale = (MutableEntityAttributesPacket) WirePackets.createPlayPacket(Server.UPDATE_ATTRIBUTES, 776);
      scale.setEntityId(10);
      scale.setAttributes(Collections.singletonList(
        Attribute.newBuilder().withAttributeKey("scale").withBaseValue(2).build()));
      client.write(Server.UPDATE_ATTRIBUTES, scale);
      assertEquals(3.9F, zombie.typeData().size().height());
      var metadata = client.metadata(10);
      metadata.setBaby(zombie.typeData(), true);
      client.write(Server.ENTITY_METADATA, metadata);
      assertEquals(0.98F * 2, zombie.boundingBox().height(), 1E-6);

      metadata.setPose(Pose.SLEEPING);
      client.write(Server.ENTITY_METADATA, metadata);
      assertEquals(0.2F, zombie.boundingBox().height(), 1E-6);
      metadata.setPose(Pose.STANDING);
      client.write(Server.ENTITY_METADATA, metadata);
      assertEquals(0.98F * 2, zombie.boundingBox().height(), 1E-6);
      assertEquals(1.95F, client.trackType(10, "zombie", true).typeData().size().height());

      Entity stand = client.trackType(11, "armor_stand", true);
      client.field(stand, "baby", "byte", out -> out.writeByte(17));
      assertEquals(0, stand.boundingBox().height());
      client.field(stand, "baby", "byte", out -> out.writeByte(1));
      assertEquals(1.975F / 2, stand.boundingBox().height(), 1E-6);
    }
  }

  @Test
  void independentNonLivingFieldsAndSpeciesSizesComeFromWireValues() throws Exception {
    try (Client client = new Client(776)) {
      Entity area = client.trackType(12, "interaction", false);
      assertEquals(1F, area.typeData().size().height());
      client.field(area, "height", "float", out -> out.writeFloat(3));
      client.field(area, "width", "float", out -> out.writeFloat(0.25F));
      assertEquals(3F, area.boundingBox().height());
      assertEquals(0.25F, area.typeData().size().width());

      Entity cloud = client.trackType(13, "area_effect_cloud", false);
      client.field(cloud, "radius", "float", out -> out.writeFloat(1.25F));
      assertEquals(2.5F, cloud.typeData().size().width());
      Entity cube = client.trackType(14, "sulfur_cube", true);
      client.field(cube, "size", "int", out -> VARINT.encode(out, 4));
      assertEquals(0.49F * 4, cube.typeData().size().width());
      Entity puffer = client.trackType(15, "pufferfish", true);
      assertEquals(0.35F, puffer.typeData().size().width());
      client.field(puffer, "puff_state", "int", out -> VARINT.encode(out, 1));
      assertEquals(0.7F * 0.7F, puffer.typeData().size().width());
      Entity sniffer = client.trackType(16, "sniffer", true);
      client.field(sniffer, "state", "sniffer_state", out -> VARINT.encode(out, 5));
      assertEquals(1.75F - 0.4F, sniffer.typeData().size().height());
    }
    try (Client client = new Client(768)) {
      Entity salmon = client.trackType(20, "salmon", true);
      client.field(salmon, "type", "string", out -> VARINT_STRING.encode(out, "large"));
      assertEquals(0.7F * 1.5F, salmon.typeData().size().width());
    }
  }

  @Test
  void pufferfishSpawnSizeChangesOnTheClientsFirstSizeRefresh() throws Exception {
    for (int protocol : new int[]{393, 498, 578, 754, 755, 776}) {
      try (Client client = new Client(protocol)) {
        Entity fish = client.trackType(15, "pufferfish", true);
        float spawn = protocol < 755 ? 0.7F : 0.35F;
        assertEquals(spawn, fish.boundingBox().width(), "spawn on " + protocol);
        fish.onUpdate();
        assertEquals(spawn, fish.boundingBox().width(), "tick before metadata on " + protocol);
        client.write(Server.ENTITY_METADATA, client.metadata(15));
        assertEquals(spawn, fish.boundingBox().height(), "empty metadata on " + protocol);
        client.field(fish, "entity_flags", "byte", out -> out.writeByte(0));
        assertEquals(protocol < 477 ? 0.35F : spawn, fish.boundingBox().width(), "flags on " + protocol);
        if (protocol >= 477) {
          client.field(fish, "pose", "pose", out -> VARINT.encode(out, 0));
          assertEquals(0.35F, fish.boundingBox().width(), "standing pose on " + protocol);
        }
        fish = client.trackType(16, "pufferfish", true);
        for (int puff : new int[]{0, 1, 2, 0}) {
          client.field(fish, "puff_state", "int", out -> VARINT.encode(out, puff));
          float width = 0.7F * (puff == 0 ? 0.5F : puff == 1 ? 0.7F : 1);
          assertEquals(width, fish.boundingBox().width(), "puff state " + puff + " on " + protocol);
        }
      }
    }
  }

  @Test
  void legacyFlagsAndModernPosesUseTheViewersPlayerHeight() throws Exception {
    for (int protocol : new int[]{47, 107, 393, 477, 776}) {
      try (Client client = new Client(protocol)) {
        Entity player = client.trackType(10, "player", true);
        var update = client.metadata(10);
        update.setEntityFlags((byte) 2);
        client.write(Server.ENTITY_METADATA, update);
        float height = protocol == 47 || protocol >= 477 ? 1.8F : 1.65F;
        assertEquals(height, player.typeData().size().height());
        if (protocol >= 477) {
          update.setPose(Pose.CROUCHING);
          client.write(Server.ENTITY_METADATA, update);
          assertEquals(1.5F, player.typeData().size().height());
        } else if (protocol == 393) {
          update.setLivingFlags((byte) 4);
          client.write(Server.ENTITY_METADATA, update);
          assertEquals(0.6F, player.typeData().size().height());
        }
      }
    }
  }

  @Test
  void slimeAndPhantomUseTheSizeRuleForTheirRelease() throws Exception {
    for (int protocol : new int[]{393, 477, 764, 766}) {
      try (Client client = new Client(protocol)) {
        Entity slime = client.trackType(10, "slime", true);
        String sizeKey = protocol < 755 ? "slime_size" : "size";
        client.field(slime, sizeKey, "int", out -> VARINT.encode(out, 3));
        float width = protocol < 477 ? 0.51000005F * 3 : protocol < 766 ? 2.04F * (0.255F * 3) : 0.52F * 3;
        assertEquals(width, slime.typeData().size().width());

        Entity phantom = client.trackType(11, "phantom", true);
        client.field(phantom, "size", "int", out -> VARINT.encode(out, 4));
        float height = protocol == 393 ? 0.9F : protocol < 764 ? 0.5F * ((0.9F + 0.8F) / 0.9F) : 0.5F * 1.6F;
        assertEquals(height, phantom.typeData().size().height(), 1E-6);
      }
    }
  }

  @Test
  void shulkerOpeningMovesOnlyTheFacePointingAwayFromItsAttachment() throws Exception {
    try (Client client = new Client(776)) {
      Entity shulker = client.trackType(10, "shulker", true);
      client.field(shulker, "attach_face", "direction", out -> VARINT.encode(out, 4)); // Attached to the west.
      client.field(shulker, "peek", "byte", out -> out.writeByte(100));
      assertEquals(0.5, shulker.boundingBox().maxX);
      for (int tick = 0; tick < 20; tick++) shulker.onUpdate();
      assertEquals(-0.5, shulker.boundingBox().minX);
      assertEquals(1.5, shulker.boundingBox().maxX, 1E-6);
      assertEquals(1.0, shulker.boundingBox().height());
      client.field(shulker, "attach_face", "direction", out -> VARINT.encode(out, 0));
      assertEquals(0.5, shulker.boundingBox().maxX);
      assertEquals(2.0, shulker.boundingBox().height(), 1E-6);
      client.field(shulker, "peek", "byte", out -> out.writeByte(0));
      for (int tick = 0; tick < 20; tick++) shulker.onUpdate();
      assertEquals(1.0, shulker.boundingBox().height(), 1E-6);
    }
  }

  @Test
  void metadataKeepsItsFlagsAndOnlyUpdatesTheAddressedEntityOnAck() throws Exception {
    for (int protocol : new int[]{47, 776}) {
      try (Client client = new Client(protocol)) {
        Entity target = client.spawn(10, "Player");
        Entity other = client.spawn(11, "Player");
        target.setResponseTracingEnabled(true);
        other.setResponseTracingEnabled(true);
        target.health = other.health = 8f;

        var metadata = client.metadata(10);
        metadata.setEntityFlags((byte) 1);
        metadata.setHealth(3f);
        assertTrue(client.binding.send(metadata).isSuccess());
        EntityMetadataPacket sent = client.readMetadata();
        assertEquals(10, sent.entityId());
        assertEquals((byte) 1, sent.entityFlags());
        assertEquals(3f, sent.health());
        assertEquals(8f, target.health);
        client.acknowledge();
        assertEquals(3f, target.health);
        assertEquals(8f, other.health);
        assertNull(client.channel.readOutbound());
      }
    }
  }

  @Test
  void samplesDisplayedTurnsOnlyAfterFeedbackAndKeepsRotationOnPositionOnlyMoves() throws Exception {
    try (Client client = new Client(776)) {
      Entity player = client.spawn(10, "Player");
      player.setResponseTracingEnabled(true);
      client.user.meta().movement().setPast(TELEPORT, 5);
      Queue<Event> samples = client.recordEvents();
      client.write(Server.ENTITY_LOOK, EntityLookWirePacket.of(776, 10, (byte) 64, (byte) -32, true));
      client.receive(PacketType.Client.CLIENT_TICK_END);
      assertTrue(samples.isEmpty());
      client.acknowledge();
      EntityMoveEvent pending = assertInstanceOf(EntityMoveEvent.class, samples.remove());
      assertFalse(pending.applyYaw() || pending.applyPitch());

      for (int tick = 1; tick <= 3; tick++) {
        client.receive(PacketType.Client.CLIENT_TICK_END);
        EntityMoveEvent turn = assertInstanceOf(EntityMoveEvent.class, samples.remove());
        assertEquals(10, turn.entityId());
        assertFalse(turn.applyX() || turn.applyY() || turn.applyZ());
        assertTrue(turn.applyYaw() && turn.applyPitch());
        assertEquals(30f * tick, turn.yaw());
        assertEquals(-15f * tick, turn.pitch());
      }

      client.write(Server.REL_ENTITY_MOVE, roundTrip(CLIENTBOUND, Server.REL_ENTITY_MOVE, 776,
        out -> out.writeByte(10).writeShort(4096).writeZero(4).writeBoolean(true)));
      client.acknowledge();
      client.receive(PacketType.Client.CLIENT_TICK_END);
      for (boolean moved : new boolean[]{false, true}) {
        EntityMoveEvent move = assertInstanceOf(EntityMoveEvent.class, samples.remove());
        assertEquals(moved, move.applyX());
        assertFalse(move.applyYaw() || move.applyPitch());
        assertEquals(90f, move.yaw());
        assertEquals(-45f, move.pitch());
      }
      assertTrue(samples.isEmpty());
    }
  }

  @Test
  void samplesOnlyChangedDimensionsOfTracedEntitiesWithoutNeedingMovement() throws Exception {
    try (Client client = new Client(776)) {
      Entity player = client.spawn(10, "Player");
      Queue<Event> samples = client.recordEvents();
      var update = client.metadata(10);
      update.setPose(Pose.CROUCHING);
      client.write(Server.ENTITY_METADATA, update);
      assertTrue(samples.isEmpty());

      player.setResponseTracingEnabled(true);
      SampleTypes.emitEntitySpawn(player, samples::add);
      assertEquals(1.5F, assertInstanceOf(EntitySpawnEvent.class, samples.remove()).size().height());
      client.write(Server.ENTITY_METADATA, update);
      assertTrue(samples.isEmpty());

      update.setPose(Pose.STANDING);
      client.write(Server.ENTITY_METADATA, update);
      EntitySizeChangeEvent standing = assertInstanceOf(EntitySizeChangeEvent.class, samples.remove());
      assertEquals(10, standing.entityId());
      assertEquals(1.8F, standing.size().height());

      var scale = (MutableEntityAttributesPacket) WirePackets.createPlayPacket(Server.UPDATE_ATTRIBUTES, 776);
      scale.setEntityId(10);
      scale.setAttributes(Collections.singletonList(
        Attribute.newBuilder().withAttributeKey("scale").withBaseValue(2).build()));
      client.write(Server.UPDATE_ATTRIBUTES, scale);
      client.write(Server.UPDATE_ATTRIBUTES, scale);
      EntitySizeChangeEvent scaled = assertInstanceOf(EntitySizeChangeEvent.class, samples.remove());
      assertEquals(1.2F, scaled.size().width());
      assertEquals(3.6F, scaled.size().height());
      assertEquals(scaled.size(), SampleTypes.hitboxSize(new LiveEnvironment(client.user).hitboxSizeOf(10)));
      assertTrue(samples.isEmpty());
    }
  }

  @Test
  void playerInteractionBoundsRetainTheLargestUnacknowledgedScale() throws Exception {
    try (Client client = new Client(776)) {
      Entity player = client.trackType(10, "player", true);
      var update = (MutableEntityAttributesPacket) WirePackets.createPlayPacket(Server.UPDATE_ATTRIBUTES, 776);
      update.setEntityId(10);
      Queue<Packet> acknowledgements = new ArrayDeque<>();
      for (double size : new double[]{2, 1, 0.5}) {
        update.setAttributes(Collections.singletonList(
          Attribute.newBuilder().withAttributeKey("scale").withBaseValue(size).build()));
        var sent = PacketEventBus.dispatch(new PacketSendEvent(client.user, update));
        if (size < 2) acknowledgements.add(sent.get(1));
        assertEquals(2.0F, player.interactionScale());
      }
      PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(client.user, acknowledgements.remove()));
      assertEquals(2.0F, player.interactionScale());
      PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(client.user, acknowledgements.remove()));
      assertEquals(0.5F, player.interactionScale());
    }
  }

  @Test
  void samplesShieldUseWhenEquipmentArrivesAfterLivingFlagsOnAMob() throws Exception {
    try (Client client = new Client(776)) {
      Entity zombie = client.trackType(10, "zombie", true);
      zombie.setResponseTracingEnabled(true);
      Queue<Event> samples = client.recordEvents();
      var metadata = client.metadata(10);
      metadata.setLivingFlags((byte) 3);
      client.write(Server.ENTITY_METADATA, metadata);
      client.acknowledge();
      client.write(Server.ENTITY_EQUIPMENT, roundTrip(CLIENTBOUND, Server.ENTITY_EQUIPMENT, 776, out -> {
        out.writeByte(10).writeByte(1);
        ItemStack.codecFor(776).encode(out, new ItemStack(MinecraftKey.withDefaultNamespace("shield"), 1, 776));
      }));
      assertTrue(samples.isEmpty());
      client.acknowledge();
      assertEquals(Hand.OFF_HAND, assertInstanceOf(EntityShieldBlockingEvent.class, samples.remove()).hand());
      assertTrue(samples.isEmpty());
    }
  }

  @Test
  void recordsAnimatedResizesOnClientTicks() throws Exception {
    try (Client client = new Client(776)) {
      Entity shulker = client.trackType(10, "shulker", true);
      shulker.setResponseTracingEnabled(true);
      Queue<Event> samples = client.recordEvents();
      client.user.meta().movement().setPast(TELEPORT, 5);
      client.field(shulker, "peek", "byte", out -> out.writeByte(100));
      assertTrue(samples.isEmpty());
      client.receive(PacketType.Client.CLIENT_TICK_END);
      EntitySizeChangeEvent change = assertInstanceOf(EntitySizeChangeEvent.class, samples.remove());
      assertEquals(10, change.entityId());
      assertEquals(1.05F, change.size().height());
      assertTrue(samples.isEmpty());
    }
  }

  @Test
  void shieldBotOnlyDropsItsShieldForAxeAttacksAndRecoversOncePerCooldown() throws Exception {
    var renderer = new DebugBoxRenderer();
    feedback.linker.linkSubscriptionsIn(renderer);
    renderer.enable();
    for (int protocol : PacketTypeRegistries.serverbound().supportedProtocolVersions()) {
      if (protocol < 107) continue;
      try (Client client = new Client(protocol)) {
        client.channel.freezeTime();
        User user = client.user;
        renderer.toggleShieldBot(user);
        client.assertWritten(Server.PLAYER_INFO);
        if (protocol < 764) {
          client.assertWritten(Server.NAMED_ENTITY_SPAWN);
          client.assertWritten(Server.ENTITY_HEAD_ROTATION);
        } else {
          client.assertWritten(Server.SPAWN_ENTITY);
        }
        Entity bot = user.meta().connection().clientEntities().iterator().next();
        assertTrue(bot.isPlayer);
        client.assertWritten(Server.ENTITY_EQUIPMENT);
        client.acknowledge();
        client.assertWritten(Server.ENTITY_METADATA);
        client.acknowledge();
        if (protocol < 761) client.assertWritten(Server.PLAYER_INFO);
        assertEquals(PlayerHand.OFF_HAND, bot.blockingHand());

        var inventory = user.meta().inventory().playerInventory();
        inventory.updateHandEquipment(PlayerHand.MAIN_HAND,
          new ItemStack(MinecraftKey.withDefaultNamespace("diamond_pickaxe"), 1, protocol)).getAsBoolean();
        assertTrue(client.interact(bot.entityId(), true));
        inventory.updateHandEquipment(PlayerHand.MAIN_HAND,
          new ItemStack(MinecraftKey.withDefaultNamespace("diamond_axe"), 1, protocol)).getAsBoolean();
        assertFalse(client.interact(42, true));
        assertTrue(client.interact(bot.entityId(), false));
        assertNull(client.channel.readOutbound());

        assertTrue(client.interact(bot.entityId(), true));
        client.assertWritten(Server.ENTITY_METADATA);
        client.acknowledge();
        assertFalse(bot.isShieldRaised());
        assertTrue(bot.isHoldingShield());
        client.advanceSeconds(4);
        assertTrue(client.interact(bot.entityId(), true));
        assertNull(client.channel.readOutbound());
        client.advanceSeconds(1);
        client.assertWritten(Server.ENTITY_METADATA);
        client.acknowledge();
        assertTrue(bot.isShieldRaised());

        assertTrue(client.interact(bot.entityId(), true));
        client.assertWritten(Server.ENTITY_METADATA);
        client.acknowledge();
        assertFalse(bot.isShieldRaised());
        renderer.toggleShieldBot(user);
        client.assertWritten(Server.ENTITY_DESTROY);
        if (protocol >= 761) client.assertWritten(Server.PLAYER_INFO_REMOVE);
        assertTrue(user.meta().connection().playerProfileNames.isEmpty());
        assertFalse(client.interact(bot.entityId(), true));
        client.advanceSeconds(5);
        assertNull(client.channel.readOutbound());
      }
    }
    renderer.disable();
  }

  @Test
  void seedsLegacyArmorWhenTracingStartsAndRecordsItsRemoval() throws Exception {
    try (Client client = new Client(47)) {
      client.write(Server.NAMED_ENTITY_SPAWN, roundTrip(CLIENTBOUND, Server.NAMED_ENTITY_SPAWN, 47, out -> {
        VARINT.encode(out, 10);
        out.writeZero(16 + 12 + 2); // UUID, position, rotation.
        out.writeShort(267).writeByte(127); // Iron sword and empty metadata.
      }));
      Entity player = client.user.meta().connection().clientEntityById(10);
      Queue<Event> samples = client.recordEvents();
      LiveEnvironment live = new LiveEnvironment(client.user);
      Packet helmet = roundTrip(CLIENTBOUND, Server.ENTITY_EQUIPMENT, 47, out -> {
        out.writeByte(10).writeShort(4);
        ItemStack.codecFor(47).encode(out, new ItemStack(MinecraftKey.withDefaultNamespace("golden_helmet"), 1, 47));
      });
      client.write(Server.ENTITY_EQUIPMENT, helmet);
      assertNull(live.equipment(10, Slot.HEAD));
      client.acknowledge();
      assertTrue(samples.isEmpty());
      assertEquals("GOLDEN_HELMET", live.equipment(10, Slot.HEAD).type());
      player.setResponseTracingEnabled(true);
      SampleTypes.emitEntitySpawn(player, samples::add);
      assertInstanceOf(EntitySpawnEvent.class, samples.remove());
      assertEquipment(samples, Slot.MAIN_HAND, "IRON_SWORD");
      assertEquipment(samples, Slot.HEAD, "GOLDEN_HELMET");
      assertTrue(samples.isEmpty());

      client.write(Server.ENTITY_EQUIPMENT, roundTrip(CLIENTBOUND, Server.ENTITY_EQUIPMENT, 47,
        out -> out.writeByte(10).writeShort(4).writeShort(-1)));
      assertTrue(samples.isEmpty());
      client.acknowledge();
      assertEquipment(samples, Slot.HEAD, null);
      assertNull(live.equipment(10, Slot.HEAD));
      assertTrue(PacketEventBus.dispatch(new PacketSendEvent(client.user, helmet, true)).isEmpty());
      assertNull(live.equipment(10, Slot.HEAD));
      assertTrue(samples.isEmpty());
    }
  }

  @Test
  void samplesOnlyAcknowledgedSwingsOfTheSameTracedPlayer() throws Exception {
    try (Client client = new Client(776)) {
      Entity player = client.spawn(10, "Player");
      Entity zombie = client.trackType(11, "zombie", true);
      zombie.setResponseTracingEnabled(true);
      Queue<Event> samples = client.recordEvents();
      Packet main = SwingAnimationWirePacket.mainHand(776, 10);
      client.write(Server.ANIMATION, main);
      player.setResponseTracingEnabled(true);
      client.write(Server.ANIMATION, SwingAnimationWirePacket.mainHand(776, 11));
      client.write(Server.ANIMATION, SwingAnimationWirePacket.mainHand(776, client.user.entityId()));
      client.write(Server.ANIMATION, roundTrip(CLIENTBOUND, Server.ANIMATION, 776, out -> out.writeByte(10).writeByte(4)));
      assertTrue(PacketEventBus.dispatch(new PacketSendEvent(client.user, main, true)).isEmpty());
      assertNull(client.channel.readOutbound());
      assertTrue(samples.isEmpty());

      client.write(Server.ANIMATION, main);
      assertTrue(samples.isEmpty());
      client.acknowledge();
      EntitySwingEvent swing = assertInstanceOf(EntitySwingEvent.class, samples.remove());
      assertEquals(10, swing.entityId());
      assertEquals(Hand.MAIN_HAND, swing.hand());
      client.write(Server.ANIMATION, roundTrip(CLIENTBOUND, Server.ANIMATION, 776, out -> out.writeByte(10).writeByte(3)));
      client.acknowledge();
      assertEquals(Hand.OFF_HAND, assertInstanceOf(EntitySwingEvent.class, samples.remove()).hand());

      var pending = PacketEventBus.dispatch(new PacketSendEvent(client.user, main));
      client.spawn(10, "Player").setResponseTracingEnabled(true);
      PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(client.user, pending.get(1)));
      assertTrue(samples.isEmpty());
    }
  }

  @Test
  void samplesDedicatedSwingAnimationsWithTheirHand() throws Exception {
    try (Client client = new Client(777)) {
      client.trackType(10, "player", true).setResponseTracingEnabled(true);
      Queue<Event> samples = client.recordEvents();
      client.write(Server.SWING_ANIMATION, roundTrip(CLIENTBOUND, Server.SWING_ANIMATION, 777,
        out -> out.writeByte(10).writeByte(0).writeByte(0).writeByte(6)));
      assertNull(client.channel.readOutbound());
      client.write(Server.SWING_ANIMATION, SwingAnimationWirePacket.mainHand(777, 10));
      assertTrue(samples.isEmpty());
      client.acknowledge();
      assertEquals(Hand.MAIN_HAND, assertInstanceOf(EntitySwingEvent.class, samples.remove()).hand());
      client.write(Server.SWING_ANIMATION, roundTrip(CLIENTBOUND, Server.SWING_ANIMATION, 777,
        out -> out.writeByte(10).writeByte(1).writeByte(2).writeByte(6)));
      client.acknowledge();
      assertEquals(Hand.OFF_HAND, assertInstanceOf(EntitySwingEvent.class, samples.remove()).hand());
      assertTrue(samples.isEmpty());
    }
  }

  private static void assertEquipment(Queue<Event> samples, Slot slot, String type) {
    EntityEquipmentEvent event = assertInstanceOf(EntityEquipmentEvent.class, samples.remove());
    assertEquals(10, event.entityId());
    assertEquals(slot, event.slot());
    assertEquals(type, event.item() == null ? null : event.item().type());
  }

  @Test
  void shieldUseFollowsTheAcknowledgedHandAndEquipmentForEachSpawn() throws Exception {
    try (Client client = new Client(776)) {
      Entity player = client.spawn(10, "Player");
      player.setResponseTracingEnabled(true);
      Queue<Event> samples = client.recordEvents();
      Packet equipment = roundTrip(CLIENTBOUND, Server.ENTITY_EQUIPMENT, 776, out -> {
        VARINT.encode(out, 10);
        out.writeByte(0x80); // Main hand, followed by another slot.
        ItemStack.codecFor(776).encode(out, new ItemStack(MinecraftKey.withDefaultNamespace("bow"), 1, 776));
        out.writeByte(1);
        ItemStack.codecFor(776).encode(out, new ItemStack(MinecraftKey.withDefaultNamespace("shield"), 1, 776));
      });
      client.write(Server.ENTITY_EQUIPMENT, equipment);
      assertFalse(player.isHoldingShield());
      assertTrue(samples.isEmpty());
      client.acknowledge();
      assertEquipment(samples, Slot.MAIN_HAND, "BOW");
      assertEquipment(samples, Slot.OFF_HAND, "SHIELD");
      assertTrue(player.isHoldingShield());
      assertFalse(player.isShieldRaised());

      var metadata = client.metadata(10);
      metadata.setLivingFlags((byte) 1);
      client.write(Server.ENTITY_METADATA, metadata);
      client.acknowledge();
      assertFalse(player.isShieldRaised()); // Using the bow.
      metadata.setLivingFlags((byte) 3);
      client.write(Server.ENTITY_METADATA, metadata);
      assertFalse(player.isShieldRaised());
      assertTrue(samples.isEmpty());
      client.acknowledge();
      assertTrue(player.isShieldRaised());
      EntityShieldBlockingEvent raised = assertInstanceOf(EntityShieldBlockingEvent.class, samples.remove());
      assertEquals(10, raised.entityId());
      assertEquals(Hand.OFF_HAND, raised.hand());
      assertEquals(PlayerHand.OFF_HAND, new LiveEnvironment(client.user).blockingHand(10));
      client.write(Server.ENTITY_METADATA, metadata);
      client.acknowledge();
      assertTrue(samples.isEmpty());

      SampleTypes.emitEntitySpawn(player, samples::add);
      assertInstanceOf(EntitySpawnEvent.class, samples.remove());
      assertEquipment(samples, Slot.MAIN_HAND, "BOW");
      assertEquipment(samples, Slot.OFF_HAND, "SHIELD");
      assertEquals(Hand.OFF_HAND, assertInstanceOf(EntityShieldBlockingEvent.class, samples.remove()).hand());

      var unrelated = client.metadata(10);
      unrelated.setEntityFlags((byte) 0);
      client.write(Server.ENTITY_METADATA, unrelated);
      assertNull(client.channel.readOutbound());
      assertTrue(player.isShieldRaised());
      metadata.setLivingFlags((byte) 2); // Off-hand bit alone is inactive.
      assertTrue(PacketEventBus.dispatch(new PacketSendEvent(client.user, metadata, true)).isEmpty());
      assertTrue(player.isShieldRaised());
      assertTrue(samples.isEmpty());
      client.write(Server.ENTITY_METADATA, metadata);
      client.acknowledge();
      assertFalse(player.isShieldRaised());
      assertTrue(player.isHoldingShield());
      assertFalse(assertInstanceOf(EntityShieldBlockingEvent.class, samples.remove()).blocking());

      client.write(Server.ENTITY_STATUS, roundTrip(CLIENTBOUND, Server.ENTITY_STATUS, 776, out -> out.writeInt(10).writeByte(55)));
      client.acknowledge();
      assertEquipment(samples, Slot.MAIN_HAND, "SHIELD");
      assertEquipment(samples, Slot.OFF_HAND, "BOW");
      metadata.setLivingFlags((byte) 1);
      client.write(Server.ENTITY_METADATA, metadata);
      client.acknowledge();
      assertTrue(player.isShieldRaised());
      assertEquals(Hand.MAIN_HAND, assertInstanceOf(EntityShieldBlockingEvent.class, samples.remove()).hand());

      Packet swap = roundTrip(CLIENTBOUND, Server.ENTITY_STATUS, 776, out -> out.writeInt(10).writeByte(55));
      client.write(Server.ENTITY_STATUS, swap);
      assertTrue(samples.isEmpty());
      client.acknowledge();
      assertEquipment(samples, Slot.MAIN_HAND, "BOW");
      assertEquipment(samples, Slot.OFF_HAND, "SHIELD");
      assertFalse(assertInstanceOf(EntityShieldBlockingEvent.class, samples.remove()).blocking());
      client.write(Server.ENTITY_STATUS, swap);
      client.acknowledge();
      assertEquipment(samples, Slot.MAIN_HAND, "SHIELD");
      assertEquipment(samples, Slot.OFF_HAND, "BOW");
      assertEquals(Hand.MAIN_HAND, assertInstanceOf(EntityShieldBlockingEvent.class, samples.remove()).hand());

      client.write(Server.ENTITY_EQUIPMENT, roundTrip(CLIENTBOUND, Server.ENTITY_EQUIPMENT, 776,
        out -> out.writeByte(10).writeByte(0).writeByte(0))); // Empty main hand.
      assertTrue(player.isShieldRaised());
      client.acknowledge();
      assertFalse(player.isShieldRaised());
      assertFalse(player.isHoldingShield());
      assertEquipment(samples, Slot.MAIN_HAND, null);
      assertFalse(assertInstanceOf(EntityShieldBlockingEvent.class, samples.remove()).blocking());

      metadata.setLivingFlags((byte) 3);
      client.write(Server.ENTITY_METADATA, metadata);
      client.acknowledge();
      var pendingEquipment = PacketEventBus.dispatch(new PacketSendEvent(client.user, equipment));
      Entity replacement = client.spawn(10, "Player");
      PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(client.user, pendingEquipment.get(1)));
      assertTrue(player.isHoldingShield());
      assertTrue(player.isShieldRaised());
      assertFalse(replacement.isHoldingShield());
      assertTrue(samples.isEmpty());
    }
  }

  @Test
  void legacyPlayerSpawnCanAlreadyHaveItsOffHandRaised() throws Exception {
    try (Client client = new Client(107)) {
      client.write(Server.NAMED_ENTITY_SPAWN, roundTrip(CLIENTBOUND, Server.NAMED_ENTITY_SPAWN, 107, out -> {
        VARINT.encode(out, 10);
        out.writeZero(16 + 24 + 2); // UUID, position, rotation.
        out.writeByte(5).writeByte(0).writeByte(3).writeByte(255);
      }));
      Entity player = client.user.meta().connection().clientEntityById(10);
      assertFalse(player.isShieldRaised());
      client.write(Server.ENTITY_EQUIPMENT, roundTrip(CLIENTBOUND, Server.ENTITY_EQUIPMENT, 107, out -> {
        out.writeByte(10).writeByte(1);
        ItemStack.codecFor(107).encode(out, new ItemStack(MinecraftKey.withDefaultNamespace("shield"), 1, 107));
      }));
      client.acknowledge();
      assertTrue(player.isShieldRaised());
    }
  }

  @Test
  void nearbyShulkerPeekAndTracedHealthShareTheAcknowledgement() throws Exception {
    try (Client client = new Client(776)) {
      Entity shulker = client.track(10, "Shulker");
      shulker.setResponseTracingEnabled(true);
      var movement = client.user.meta().movement();
      movement.positionY = shulker.position.posY = 64;
      var packet = roundTrip(CLIENTBOUND, Server.ENTITY_METADATA, 776, out -> {
        VARINT.encode(out, 10);
        out.writeByte(17).writeByte(0).writeByte(35); // Peek
        out.writeByte(9).writeByte(3).writeFloat(5f); // Health
        out.writeByte(255);
      });
      client.write(Server.ENTITY_METADATA, packet);
      assertEquals(0, movement.shulkerYToleranceRemaining);
      assertEquals(0f, shulker.health);
      client.acknowledge();
      assertEquals(20, movement.shulkerYToleranceRemaining);
      assertEquals(5f, shulker.health);
      assertNull(client.channel.readOutbound());
    }
  }

  @Test
  void repeatedRocketAttachmentsCountOnceAfterTheNativeAck() throws Exception {
    try (Client client = new Client(776)) {
      client.spawn(10, "FireworkRocket");
      var movement = client.user.meta().movement();
      movement.gliding = true;
      var packet = client.metadata(10);
      packet.setAttachedEntityId(client.user.entityId());
      ItemStack rocket = new ItemStack(MinecraftKey.withDefaultNamespace("firework_rocket"), 1, 776);
      rocket.setComponents(rocket.components().with(MinecraftKey.withDefaultNamespace("fireworks"),
        ItemComponentValue.fields(Map.of("flight_duration", ItemComponentValue.of(3), "explosions", ItemComponentValue.list(java.util.List.of())))));
      client.user.meta().inventory().playerInventory().restoreContents(Map.of(40, rocket));
      client.write(Server.ENTITY_METADATA, packet);
      assertEquals(0, movement.activeFireworkRockets());
      assertEquals(1, movement.fireworkRocketsPower);
      client.user.meta().inventory().playerInventory().restoreContents(Map.of());
      // Dispatch a repeat while the attachment is still pending.
      assertEquals(1, PacketEventBus.dispatch(new PacketSendEvent(client.user, packet)).size());
      client.acknowledge();
      assertEquals(1, movement.activeFireworkRockets());
      while (!scheduled.isEmpty()) scheduled.remove().run();
      client.channel.runPendingTasks();
      assertEquals(3, movement.fireworkRocketsPower);
      assertNull(client.channel.readOutbound());
    }
  }

  @Test
  void singleIdDestroyLayoutAlsoOrdersRespawnBeforeTheSecondDestroy() throws Exception {
    try (Client client = new Client(755)) {
      var connection = client.user.meta().connection();
      Entity original = client.spawn(10, "Player");
      client.destroy(false, 10);
      var reply = client.respawnPlayer(10);
      Entity replacement = connection.serverEntityById(10);
      client.destroy(false, 10);
      assertSame(original, connection.clientEntityById(10));
      PacketEventBus.dispatch(reply);
      assertSame(replacement, connection.clientEntityById(10));
      NativeFeedbackTestSupport.acknowledgeNextFeedback(client.user);
      assertNull(connection.clientEntityById(10));
    }
  }

  private final class Client implements AutoCloseable {
    private final EmbeddedChannel channel = new EmbeddedChannel();
    private final Binding binding;
    private final User user;

    Client(int protocol) throws Exception {
      channel.pipeline().addLast("via-decoder", new ChannelInboundHandlerAdapter());
      channel.pipeline().addLast("via-encoder", new ChannelOutboundHandlerAdapter());
      binding = Binding.bind(channel);
      var world = FakeWorldFactory.createWorld((name, args) -> null);
      UUID id = UUID.randomUUID();
      var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
        case "getUniqueId" -> id;
        case "isOnline" -> true;
        case "getWorld" -> world;
        case "getLocation" -> new Location(world, 0, 64, 0);
        default -> null;
      });
      user = UserFactory.createTestUserFor(player, (ignored, method) -> switch (method) {
        case "protocolVersion" -> protocol;
        case "binding" -> binding;
        default -> null;
      });
      UserRepository.manuallyRegisterUser(player, user);
      var boundUser = Binding.class.getDeclaredField("user");
      boundUser.setAccessible(true);
      boundUser.set(binding, user);
      var version = Binding.class.getDeclaredField("protocolVersion");
      version.setAccessible(true);
      version.set(binding, protocol);
      var state = Binding.class.getDeclaredField("connectionState");
      state.setAccessible(true);
      state.set(binding, ConnectionState.PLAY);
    }

    @SuppressWarnings("unchecked")
    Queue<Event> recordEvents() throws ReflectiveOperationException {
      Queue<Event> events = new ArrayDeque<>();
      Nayoro nayoro = new Nayoro();
      feedback.register(nayoro);
      Field recording = Nayoro.class.getDeclaredField("recording");
      recording.setAccessible(true);
      ((Map<UUID, Boolean>) recording.get(nayoro)).put(user.id(), true);
      EventSink sink = new EventSink() {
        @Override
        public void visitAny(Event event) {
          events.add(event);
        }

        @Override
        public String name() {
          return "entity-test";
        }
      };
      Field sinks = Nayoro.class.getDeclaredField("eventSinks");
      sinks.setAccessible(true);
      sinks.set(nayoro, UserLocal.withInitial(() -> Collections.singleton(sink)));
      return events;
    }

    Packet position(Server type, int id, double x) {
      var packet = (Packet & MutableEntityPositionUpdate) WirePackets.createPlayPacket(type, user.protocolVersion());
      packet.setEntityId(id);
      packet.setPosition(new Position(x, 64, 0));
      return packet;
    }

    Packet spawnPacket(int id, String name) {
      int protocol = user.protocolVersion();
      boolean namedPlayer = protocol < 764 && name.equals("Player");
      Server kind = namedPlayer ? Server.NAMED_ENTITY_SPAWN : Server.SPAWN_ENTITY;
      return roundTrip(CLIENTBOUND, kind, protocol, out -> {
        VARINT.encode(out, id);
        out.writeZero(16);
        if (!namedPlayer) {
          VARINT.encode(out, switch (name) {
            case "Player" -> 156;
            case "EndCrystal" -> 45;
            default -> 53;
          }); // 26.2 registry
        }
        if (protocol == 47) out.writeInt(-16).writeInt(2048).writeInt(96);
        else out.writeDouble(-0.5).writeDouble(64).writeDouble(3);
        if (namedPlayer) {
          out.writeZero(2);
          if (protocol == 47) out.writeShort(0).writeByte(127);
        } else {
          out.writeZero(5); // zero LP velocity, three angles, zero data
        }
      });
    }

    PacketReceiveEvent respawnPlayer(int id) {
      Packet spawn = spawnPacket(id, "Player");
      assertTrue(binding.send(spawn).isSuccess());
      var reply = readAcknowledgement();
      assertWritten((Server) spawn.type());
      return reply;
    }

    Entity spawn(int id, String name) {
      Packet packet = spawnPacket(id, name);
      write((Server) packet.type(), packet);
      Entity entity = user.meta().connection().serverEntityById(id);
      assertNotNull(entity);
      assertEquals(-0.5, entity.immediateServerPosition.getX());
      assertEquals(name.equals("Player"), entity.isPlayer);
      return entity;
    }

    MutableEntityMetadataPacket metadata(int id) {
      MutableEntityMetadataPacket packet = WirePackets.createPlayPacket(Server.ENTITY_METADATA, user.protocolVersion());
      packet.setEntityId(id);
      return packet;
    }

    EntityMetadataPacket readMetadata() {
      ByteBuf sent = channel.readOutbound();
      assertNotNull(sent);
      try {
        return WirePackets.decodePacket(CLIENTBOUND, ConnectionState.PLAY, user.protocolVersion(), sent);
      } finally {
        sent.release();
      }
    }

    Entity trackType(int id, String name, boolean living) {
      EntityTypeData type = EntitySpawnWirePacket.typeByName(user.protocolVersion(), name, living);
      return tracker.processEntitySpawn(user, id, type, new Position(), name.equals("player"));
    }

    void field(Entity entity, String key, String serializer, Consumer<ByteBuf> writeValue) {
      int protocol = user.protocolVersion();
      var registry = EntityMetadataRegistry.forProtocol(protocol);
      int index = registry.indexOf(entity.entityName(), key);
      assertTrue(index >= 0, key);
      int serializerId = 0;
      while (!registry.serializer(serializerId).name.equals(serializer)) serializerId++;
      int id = serializerId;
      write(Server.ENTITY_METADATA, roundTrip(CLIENTBOUND, Server.ENTITY_METADATA, protocol, out -> {
        VARINT.encode(out, entity.entityId());
        out.writeByte(index);
        VARINT.encode(out, id);
        writeValue.accept(out);
        out.writeByte(255);
      }));
    }

    Entity track(int id, String name) {
      Entity entity = new Entity(id, new EntityTypeData(name, HitboxSize.of(1f, 2f), 0, true, 0), false);
      user.meta().connection().enterEntity(entity);
      return entity;
    }

    void destroy(boolean cancelled, int... ids) {
      int protocol = user.protocolVersion();
      Packet packet = roundTrip(CLIENTBOUND, Server.ENTITY_DESTROY, protocol, out -> {
        if (protocol != 755) VARINT.encode(out, ids.length);
        for (int id : ids) VARINT.encode(out, id);
      });
      if (cancelled) {
        var event = new PacketSendEvent(user, packet, true);
        assertTrue(PacketEventBus.dispatch(event).isEmpty());
      } else {
        write(Server.ENTITY_DESTROY, packet);
      }
    }

    void write(Server type, Packet packet) {
      assertTrue(binding.send(packet).isSuccess());
      assertWritten(type);
    }

    void writeSilently(Server type, Packet packet) {
      assertTrue(binding.sendSilently(packet).isSuccess());
      assertWritten(type);
    }

    private void assertWritten(Server type) {
      ByteBuf sent = channel.readOutbound();
      assertNotNull(sent);
      try {
        assertEquals(de.jpx3.intave.registry.PacketTypeRegistries.clientbound()
          .idOf(ConnectionState.PLAY, type, user.protocolVersion()), VARINT.decode(sent));
      } finally {
        sent.release();
      }
    }

    ByteBuf inboundPacket(PacketType.Client type) {
      int protocol = user.protocolVersion();
      Packet packet = WirePackets.createPlayPacket(type, protocol);
      ByteBuf input = channel.alloc().buffer();
      WirePackets.encodePacket(ConnectionState.PLAY, packet, protocol, input);
      return input;
    }

    void receive(PacketType.Client type) {
      ByteBuf input = inboundPacket(type);
      assertTrue(channel.writeInbound(input));
      ByteBuf forwarded = channel.readInbound();
      try {
        assertSame(input, forwarded);
      } finally {
        forwarded.release();
      }
    }

    void advanceSeconds(int seconds) {
      channel.advanceTimeBy(seconds, TimeUnit.SECONDS);
      channel.runScheduledPendingTasks();
    }

    boolean interact(int target, boolean attack) {
      int protocol = user.protocolVersion();
      var type = attack && protocol >= 775 ? ATTACK_ENTITY : USE_ENTITY;
      Packet packet = WirePackets.createPlayPacket(type, protocol);
      var interaction = (MutableEntityInteraction) packet;
      interaction.setEntityId(target);
      if (attack) interaction.setAction(EntityUseAction.ATTACK);
      binding.sendServerboundPacket(packet);
      ByteBuf forwarded = channel.readInbound();
      if (forwarded == null) return true;
      forwarded.release();
      return false;
    }

    int useEntity(PacketType.Client type, int target, byte[] actionData) {
      int packetId = PacketTypeRegistries.serverbound().idOf(ConnectionState.PLAY, type, user.protocolVersion());
      ByteBuf input = channel.alloc().buffer();
      VARINT.encode(input, packetId);
      VARINT.encode(input, target);
      input.writeBytes(actionData);
      assertTrue(channel.writeInbound(input));
      ByteBuf forwarded = channel.readInbound();
      try {
        assertEquals(packetId, VARINT.decode(forwarded));
        int forwardedTarget = VARINT.decode(forwarded);
        byte[] forwardedAction = new byte[forwarded.readableBytes()];
        forwarded.readBytes(forwardedAction);
        assertArrayEquals(actionData, forwardedAction);
        return forwardedTarget;
      } finally {
        forwarded.release();
      }
    }

    void acknowledge() {
      var ack = readAcknowledgement();
      PacketEventBus.dispatch(ack);
      assertTrue(ack.isCancelled());
    }

    PacketReceiveEvent readAcknowledgement() {
      ByteBuf output = channel.readOutbound();
      assertNotNull(output, "Expected a native feedback packet");
      try {
        int protocol = user.protocolVersion();
        Packet packet = WirePackets.decodePacket(CLIENTBOUND, ConnectionState.PLAY, protocol, output);
        NativeFeedbackTestSupport.assertFeedbackType(protocol, packet.type(), true);
        return NativeFeedbackTestSupport.acknowledgement(user, packet);
      } finally {
        output.release();
      }
    }

    @Override
    public void close() {
      UserRepository.unregisterUser(user.player());
      binding.close();
      channel.finishAndReleaseAll();
    }
  }
}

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

package de.jpx3.intave.module.dispatch;

import de.jpx3.intave.block.cache.BlockCaches;
import de.jpx3.intave.block.variant.BlockVariant;
import de.jpx3.intave.block.variant.BlockVariantRegister;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.check.movement.environment.RiptideSpin;
import de.jpx3.intave.check.movement.evaluation.DefaultSimulationEvaluator;
import de.jpx3.intave.check.movement.search.RedoSimulationSearch;
import de.jpx3.intave.check.movement.search.ThreeTickSimulationSearch;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.player.AttributeTracker;
import de.jpx3.intave.module.tracker.player.MetadataTracker;
import de.jpx3.intave.module.tracker.player.PlayerVitalsTracker;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.mutable.MutableEntityAttributesPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityMetadataPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityVelocityPacket;
import de.jpx3.intave.packet.contract.mutable.MutableExplosionPacket;
import de.jpx3.intave.packet.contract.mutable.MutableRespawnPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.connection.JoinGameFixture;
import de.jpx3.intave.packet.wire.entity.AddEntityMotionWirePacket;
import de.jpx3.intave.packet.wire.world.GameStateChangeWirePacket;
import de.jpx3.intave.player.ItemProperties;
import de.jpx3.intave.player.attribute.Attribute;
import de.jpx3.intave.player.attribute.AttributeType;
import de.jpx3.intave.player.effect.Effect;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.GameStateChangeType;
import de.jpx3.intave.share.HitboxSize;
import de.jpx3.intave.share.Input;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import io.netty.buffer.ByteBuf;
import org.bukkit.Location;
import org.bukkit.Material;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

import static de.jpx3.intave.check.movement.search.PostTickMotionType.SENT_OFFSET_MOTION;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.ENTITY_ACTION_IN;
import static de.jpx3.intave.packet.contract.PacketType.Client.PLAYER_INPUT;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.encodePayload;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.share.GameStateChangeType.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_20_1;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_20_2;
import static de.jpx3.intave.version.ProtocolVersions.VER_26_4;
import static de.jpx3.intave.version.ProtocolVersions.VER_26_4_1;
import static org.junit.jupiter.api.Assertions.*;

final class MovementDispatcherPacketTest {
  private static final int SELF = 12;
  private final MovementDispatcher dispatcher = new MovementDispatcher();
  private NativeFeedbackTestSupport feedback;

  @BeforeEach
  void link() throws Exception {
    feedback = new NativeFeedbackTestSupport();
    feedback.linker.linkSubscriptionsIn(dispatcher);
  }

  @AfterEach
  void unlink() throws Exception {
    feedback.close();
  }

  @Test
  void velocityFollowsTheLatestDeliveredJoinGame() {
    for (int protocol : new int[]{47, VER_26_4_1}) {
      User user = airborneClient(protocol);
      assertEquals(SELF, user.entityId());
      send(user, LOGIN, out -> JoinGameFixture.write(out, protocol, SELF));
      if (protocol >= VER_1_20_2) {
        receive(user, Client.CONFIGURATION_ACK, out -> {});
      }
      int destinationId = 57;
      send(user, LOGIN, out -> JoinGameFixture.write(out, protocol, destinationId));
      Packet cancelled = roundTrip(CLIENTBOUND, LOGIN, protocol, out -> JoinGameFixture.write(out, protocol, SELF));
      assertTrue(PacketEventBus.dispatch(new PacketSendEvent(user, cancelled, true)).isEmpty());

      MutableEntityVelocityPacket velocity = WirePackets.createPlayPacket(ENTITY_VELOCITY, protocol);
      velocity.setMotion(new Motion(0, 0.4, 0));
      velocity.setEntityId(destinationId);
      sendAndAcknowledgeMotion(user, velocity);
      velocity.setEntityId(SELF);
      assertEquals(1, PacketEventBus.dispatch(new PacketSendEvent(user, velocity)).size());
      var movement = user.meta().movement();
      movement.updateMovement(movement.position().add(0, 0.4, 0), Rotation.zero());
      var best = new ThreeTickSimulationSearch(false)
        .greedyFuzzyTickSearch(user, movement.mutableView(), Simulators.PLAYER).simulation();
      assertEquals(velocity.copyMotion().motionY(), best.offsetMotion().motionY(), 1.0E-9);
    }
  }

  @Test
  void attributesKeepUsingTheJoinGameIdAfterRespawn() throws Exception {
    feedback.linker.linkSubscriptionsIn(new AttributeTracker());
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    User user = client(VER_26_4_1);
    int destinationId = 57;
    send(user, LOGIN, out -> JoinGameFixture.write(out, user.protocolVersion(), destinationId));
    withQueuedSynchronization(scheduled -> {
      Packet respawn = WirePackets.createPlayPacket(RESPAWN, user.protocolVersion());
      acknowledge(user, PacketEventBus.dispatch(new PacketSendEvent(user, respawn)).getLast());
      scheduled.remove().run();
    });
    MutableEntityAttributesPacket attributes = WirePackets.createPlayPacket(UPDATE_ATTRIBUTES, user.protocolVersion());
    attributes.setEntityId(destinationId);
    attributes.setAttributes(List.of(Attribute.newBuilder().withAttributeKey("minecraft:attack_speed").withBaseValue(20).build()));
    var sent = PacketEventBus.dispatch(new PacketSendEvent(user, attributes));
    assertEquals(2, sent.size());
    acknowledge(user, sent.getLast());
    assertEquals(20, user.meta().abilities().attributeValue(AttributeType.ATTACK_SPEED));
    attributes.setEntityId(SELF);
    assertEquals(1, PacketEventBus.dispatch(new PacketSendEvent(user, attributes)).size());
  }

  @Test
  void newConnectionForTheSamePlayerKeepsBukkitLookupsSeparateFromTheLoginId() {
    User previous = client(VER_26_4_1);
    User current = client(VER_26_4_1, previous.id(), 71);
    UUID worldId = UUID.randomUUID();
    previous.meta().connection().playerWorldId = worldId;
    current.meta().connection().playerWorldId = worldId;
    UserRepository.manuallyRegisterUser(previous.player(), previous);
    try {
      send(previous, LOGIN, out -> JoinGameFixture.write(out, previous.protocolVersion(), 57));
      assertSame(previous, UserRepository.findByEntityId(current, SELF));
      assertNull(UserRepository.findByEntityId(current, 57));
      UserRepository.manuallyRegisterUser(current.player(), current);
      UserRepository.unregisterUser(previous.player());
      assertEquals(71, current.entityId());
      assertSame(current, UserRepository.findByEntityId(current, 71));
      assertNull(UserRepository.findByEntityId(current, SELF));
    } finally {
      UserRepository.unregisterUser(previous.player());
      UserRepository.unregisterUser(current.player());
    }
  }

  @Test
  void acknowledgedImpulsesCannotBeSavedForLaterPositionReports() {
    for (int protocol : new int[]{47, 768, 777, 778}) {
      for (boolean additive : new boolean[]{true, false}) {
        User user = airborneClient(protocol);
        var movement = user.meta().movement();
        sendAndAcknowledgeMotion(user, impulse(protocol, 0.25));
        double expectedY;
        if (additive) {
          sendAndAcknowledgeMotion(user, impulse(protocol, -0.125));
          expectedY = 0.125;
        } else {
          MutableEntityVelocityPacket velocity = WirePackets.createPlayPacket(ENTITY_VELOCITY, protocol);
          velocity.setEntityId(SELF);
          velocity.setMotion(new Motion(0, -0.125, 0));
          sendAndAcknowledgeMotion(user, velocity);
          expectedY = velocity.copyMotion().motionY();
        }

        // A tick ended without a position. The next report matches only the first impulse.
        movement.completeClientTick();
        movement.updateMovement(movement.position().add(0, 0.25, 0), Rotation.zero());
        var best = new ThreeTickSimulationSearch(false)
          .greedyFuzzyTickSearch(user, movement.mutableView(), Simulators.PLAYER).simulation();
        assertEquals(expectedY, best.offsetMotion().motionY(), 1.0E-9, "protocol " + protocol);
        best.environment().commitTo(movement);
        assertTrue(movement.possibleTickAmbiguousUpdates().isEmpty());
      }
    }
  }

  @Test
  void delayedAndDuplicateAcknowledgementsCannotReplayOneExplosion() {
    var evaluator = new DefaultSimulationEvaluator();
    var search = RedoSimulationSearch.of(new ThreeTickSimulationSearch(false), evaluator);
    for (int protocol : new int[]{47, 768, 777, 778}) {
      User user = airborneClient(protocol);
      var movement = user.meta().movement();
      PacketSendEvent event = new PacketSendEvent(user, impulse(protocol, 0.25));
      var sent = PacketEventBus.dispatch(event);
      assertFalse(event.dirty(), "Tracking knockback must leave the packet clean in protocol " + protocol);
      acknowledge(user, sent.getFirst());
      movement.completeClientTick();

      double expectedY = 0.25;
      for (int tick = 0; tick <= 20; tick++) {
        if (tick == 10) acknowledge(user, sent.getLast());
        if (tick > 0) {
          PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, sent.getFirst()));
          assertTrue(movement.possibleTickAmbiguousUpdates().isEmpty());
        }

        // Keep simulating after a violation so each later report also tries to reuse the push.
        double reportedY = tick == 0 ? expectedY : expectedY + 0.25;
        movement.updateMovement(movement.position().add(0, reportedY, 0), Rotation.zero());
        var best = search.greedyFuzzyTickSearch(user, movement.mutableView(), Simulators.PLAYER).simulation();
        String context = "protocol " + protocol + ", tick " + tick;
        assertEquals(expectedY, best.offsetMotion().motionY(), 1.0E-9, context);
        best.environment().commitTo(movement);
        movement.assumeOccurred(best);
        double violation = evaluator.calculateVerticalViolationIncrease(
          user, movement, best.offsetMotion().motionY(), false, false, new HashSet<>());
        if (tick == 0) {
          assertEquals(0, violation, context);
          assertTrue(movement.possibleTickAmbiguousUpdates().isEmpty(), context);
        } else {
          assertTrue(violation > 0, context);
        }

        movement.setPostTickMotionCandidates(search.afterTickMotionCandidates(
          user, movement, Simulators.PLAYER, movement.position(), SENT_OFFSET_MOTION));
        movement.setVerifiedLastPosition(movement.position(), "after explosion");
        movement.recordTickMovement(true, false);
        movement.completeClientTick();
        expectedY = (reportedY - 0.08) * 0.98F;
      }
      assertEquals(0, movement.pendingVelocityPackets.get());
      assertTrue(movement.applyPendingVelocity(Motion.newEmpty()).isZero());
    }
  }

  @Test
  void zeroKnockbackDoesNotQueueVelocity() {
    for (int protocol : new int[]{47, 768, 777, 778}) {
      User user = client(protocol);
      Packet packet = impulse(protocol, 0);
      assertEquals(List.of(packet), PacketEventBus.dispatch(new PacketSendEvent(user, packet)));
      assertEquals(0, user.meta().movement().pendingVelocityPackets.get());
      assertTrue(user.meta().movement().pendingVelocityUpdates.isEmpty());
    }
  }

  private static User airborneClient(int protocol) {
    User user = client(protocol);
    var movement = user.meta().movement();
    movement.setPosition(Position.of(0.5, 64, 0.5));
    movement.setVerifiedLastPosition(movement.position(), "airborne before explosion");
    movement.setLastOnGround(false);
    return user;
  }

  private static void sendAndAcknowledgeMotion(User user, Packet packet) {
    var sent = PacketEventBus.dispatch(new PacketSendEvent(user, packet));
    assertEquals(3, sent.size());
    acknowledge(user, sent.getFirst());
    acknowledge(user, sent.getLast());
  }

  private static Packet impulse(int protocol, double y) {
    Motion motion = new Motion(0, y, 0);
    if (protocol >= VER_26_4) return new AddEntityMotionWirePacket(SELF, motion);
    MutableExplosionPacket explosion = WirePackets.createPlayPacket(EXPLOSION, protocol);
    explosion.setDefaultEffects(protocol);
    explosion.setMotion(motion);
    return roundTrip(CLIENTBOUND, EXPLOSION, protocol, out -> encodePayload(explosion, out));
  }

  private void installTeleportController() throws ReflectiveOperationException {
    var controller = MovementDispatcher.class.getDeclaredField("teleportController");
    controller.setAccessible(true);
    controller.set(dispatcher, new TeleportController());
  }

  @Test
  void serverRotationPreservesTheWalkingStateEvenWithoutTheProtocolCheck() throws Exception {
    installTeleportController();
    for (int protocol : new int[]{768, 772, 773, 774, 776, 777, VER_26_4}) {
      User user = client(protocol);
      var movement = user.meta().movement();
      movement.setOnGround(true);
      movement.setBaseMotion(0, 0, 0.12);
      movement.lastPositionUpdate = 5;
      long tick = movement.currentTick();
      var turn = send(user, PLAYER_ROTATION, b -> {
        b.writeFloat(12);
        if (protocol >= 773) b.writeBoolean(false);
        b.writeFloat(-5);
        if (protocol >= 773) b.writeBoolean(false);
      });
      acknowledge(user, turn.get(0));
      var reply = receive(user, Client.LOOK, b -> b.writeFloat(12).writeFloat(-5).writeByte(0));
      acknowledge(user, turn.get(2));
      assertFalse(reply.isCancelled());
      assertFalse(reply.dirty());
      assertEquals(12f, movement.rotationYaw);
      assertEquals(-5f, movement.rotationPitch);
      assertEquals(12f, movement.lastRotationYaw);
      assertEquals(-5f, movement.lastRotationPitch);
      assertTrue(movement.onGround());
      assertEquals(0.12, movement.baseMotionZ());
      assertEquals(5, movement.lastPositionUpdate);
      assertEquals(tick, movement.currentTick());
    }
  }

  @Test
  void stationaryTurnResetsThePositionReminderOn1_20_1() throws Exception {
    installTeleportController();
    User user = client(VER_1_20_1);
    var movement = user.meta().movement();
    movement.lastPositionUpdate = 19;
    long tick = movement.currentTick();

    var reminder = receive(user, Client.POSITION_LOOK, buffer -> {
      Position.STREAM_CODEC.encode(buffer, movement.verifiedLastPosition());
      buffer.writeFloat(45).writeFloat(0).writeBoolean(true);
    });

    assertFalse(reminder.isCancelled());
    assertEquals(0, movement.lastPositionUpdate);
    assertEquals(tick, movement.currentTick());
  }

  @Test
  void mountedSimulatorFollowsTheClientVehicleProtocol() {
    Entity boat = new Entity(10, new EntityTypeData("Boat", HitboxSize.of(1.375F, 0.5625F), 1, false, 0), false);
    EntityTypeData horse = new EntityTypeData("Horse", HitboxSize.of(1.4F, 1.6F), 1, true, 0);
    for (MinecraftVersion server : List.of(MinecraftVersions.VER1_8_0, MinecraftVersions.VER26_3)) {
      MinecraftVersion.setCurrent(server);
      for (int protocol : new int[]{47, 107, 777}) {
        var movement = client(protocol).meta().movement();
        movement.setVehicle(boat);
        assertSame(protocol == 47 ? Simulators.PLAYER : Simulators.BOAT, Simulators.selectFor(movement),
          () -> "boat, client " + protocol + ", server " + server);
        movement.setVehicle(Entity.create(11, horse, false, protocol));
        assertSame(protocol == 47 ? Simulators.PLAYER : Simulators.MOUNT, Simulators.selectFor(movement),
          () -> "horse, client " + protocol + ", server " + server);
      }
    }
  }

  @Test
  void analogSteeringKeepsAxesAndJumpOnANewerServer() {
    for (int protocol : new int[]{47, 767}) {
      User user = client(protocol);
      var movement = user.meta().movement();
      movement.restoreRecordedVehicle(new Entity(10, null, false));
      receive(user, PLAYER_INPUT, b -> b.writeFloat(-0.98F).writeFloat(0.98F).writeByte(3));
      assertTrue(movement.legacyVehicleKeyInput);
      assertEquals(-1, movement.legacyVehicleStrafeKey);
      assertEquals(1, movement.legacyVehicleForwardKey);
      assertTrue(movement.clientPressedJump);
      assertFalse(movement.sneaking);
      assertEquals(Input.none(), movement.input);
      movement.restoreRecordedVehicle(null);
      assertFalse(movement.legacyVehicleKeyInput);
      assertEquals(0, movement.legacyVehicleStrafeKey);
      assertEquals(0, movement.legacyVehicleForwardKey);
      assertFalse(movement.clientPressedJump);
      command(user, 0);
      assertTrue(movement.sneaking);
      command(user, 1);
      assertFalse(movement.sneaking);
    }
  }

  @Test
  void analogSteeringCannotSetWalkingKeysWithoutTheProtocolCheck() {
    for (int protocol : new int[]{47, 767}) {
      User user = client(protocol);
      var movement = user.meta().movement();
      receive(user, PLAYER_INPUT, b -> b.writeFloat(-0.98F).writeFloat(0.98F).writeByte(3));
      assertFalse(movement.legacyVehicleKeyInput);
      assertEquals(0, movement.legacyVehicleStrafeKey);
      assertEquals(0, movement.legacyVehicleForwardKey);
      assertFalse(movement.clientPressedJump);
      assertFalse(movement.sneaking);
    }
  }

  @Test
  void sneakUsesTheClientCommandUntil1216EvenOnALegacyServer() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    for (int protocol : new int[]{768, 770, 771, 776, 777}) {
      User user = client(protocol);
      var movement = user.meta().movement();
      boolean usesCommand = protocol < 771;
      if (usesCommand) {
        receive(user, PLAYER_INPUT, b -> b.writeByte(32));
        assertFalse(movement.sneaking);
        command(user, 0);
      }
      receive(user, PLAYER_INPUT, b -> b.writeByte(33));
      assertTrue(movement.sneaking);
      assertTrue(movement.input.forwardKey());
      assertTrue(movement.input.sneakKey());
      assertFalse(movement.legacyVehicleKeyInput);
      receive(user, PLAYER_INPUT, b -> b.writeByte(1));
      assertTrue(movement.lastInput.sneakKey());
      assertEquals(usesCommand, movement.sneaking);
      if (usesCommand) command(user, 1);
      assertFalse(movement.sneaking);

      command(user, usesCommand ? 3 : 1);
      assertTrue(movement.sprinting);
      command(user, usesCommand ? 4 : 2);
      assertFalse(movement.sprinting);
    }
  }

  @Test
  void cancelledSneakDoesNotCommitThePackedKeys() {
    User user = client(776);
    user.meta().punishment().timeLastSneakToggleCancel = System.currentTimeMillis();
    assertTrue(receive(user, PLAYER_INPUT, b -> b.writeByte(33)).isCancelled());
    assertEquals(Input.none(), user.meta().movement().input);
    User legacy = client(47);
    legacy.meta().punishment().timeLastSneakToggleCancel = System.currentTimeMillis();
    assertTrue(command(legacy, 0).isCancelled());
  }

  @Test
  @SuppressWarnings("unchecked")
  void sleepAndWakeBeforeTheFirstAcknowledgementApplyInOrder() throws Exception {
    var field = BlockVariantRegister.class.getDeclaredField("blockVariants");
    field.setAccessible(true);
    var variants = (Map<Material, Map<Integer, BlockVariant>>) field.get(null);
    var missingBed = (BlockVariant) Proxy.newProxyInstance(BlockVariant.class.getClassLoader(),
      new Class<?>[]{BlockVariant.class}, (proxy, method, args) -> null);
    var previous = variants.put(Material.AIR, Map.of(0, missingBed));
    try {
      User user = client(47);
      var bed = new BlockPosition(-3, 64, 5);
      var entered = send(user, BED, b -> {
        VARINT.encode(b, SELF);
        BlockPosition.LEGACY_STREAM_CODEC.encode(b, bed);
      });
      var left = send(user, ANIMATION, b -> b.writeByte(SELF).writeByte(2));
      var movement = user.meta().movement();
      assertNull(movement.sleepingBedPosition);
      acknowledge(user, entered.get(1));
      assertEquals(bed, movement.sleepingBedPosition);
      acknowledge(user, left.get(1));
      assertNull(movement.sleepingBedPosition);
    } finally {
      if (previous == null) variants.remove(Material.AIR);
      else variants.put(Material.AIR, previous);
    }
  }

  @Test
  void onlyThePlayersWakeAnimationQueuesFeedbackOnEachProtocol() {
    for (int protocol : new int[]{47, 776, 777}) {
      User user = client(protocol);
      int wake = protocol == 777 ? 0 : 2;
      for (int id : new int[]{0, 1, 2, 3, 5, 255}) {
        var sent = send(user, ANIMATION, b -> b.writeByte(SELF).writeByte(id));
        assertEquals(id == wake ? 2 : 1, sent.size(), "protocol " + protocol + ", animation " + id);
        if (id == wake) acknowledge(user, sent.get(1));
      }
      assertEquals(1, send(user, ANIMATION, b -> b.writeByte(SELF + 1).writeByte(wake)).size());
    }
  }

  @Test
  void rainThresholdFollowsAcknowledgedPacketsForEachPlayer() {
    User user = client(777);
    User other = client(777);
    var cancelled = new GameStateChangeWirePacket(RAIN_LEVEL_CHANGE.id(), 1F);
    assertTrue(PacketEventBus.dispatch(new PacketSendEvent(user, cancelled, true)).isEmpty());
    assertEquals(1, send(user, GAME_STATE_CHANGE, b -> b.writeByte(255).writeFloat(1F)).size());
    assertEquals(1, weather(user, THUNDER_LEVEL_CHANGE, 1F).size());
    assertEquals(1, weather(user, RAIN_LEVEL_CHANGE, Float.NaN).size());
    assertEquals(1, weather(user, RAIN_LEVEL_CHANGE, Math.nextDown(0.2F)).size());
    // Level.isRaining compares the float level to the double literal 0.2.
    var wet = weather(user, RAIN_LEVEL_CHANGE, 0.2F);
    assertEquals(1, weather(user, RAIN_LEVEL_CHANGE, 0.8F).size());
    var dry = weather(user, RAIN_LEVEL_CHANGE, 0.1F);
    assertFalse(ItemProperties.wetForRiptide(user));
    acknowledge(user, wet.get(1));
    assertTrue(ItemProperties.wetForRiptide(user));
    assertFalse(ItemProperties.wetForRiptide(other));
    acknowledge(user, dry.get(1));
    assertFalse(ItemProperties.wetForRiptide(user));
    assertEquals(0, user.meta().connection().feedbackQueue().size());
  }

  @Test
  void rainEventsInitializeTheClientsFadeBeforeLevelUpdates() {
    User user = client(404);
    assertEquals(1, weather(user, BEGIN_RAIN, 1F).size());
    acknowledge(user, weather(user, RAIN_LEVEL_CHANGE, 1F).get(1));
    assertTrue(ItemProperties.wetForRiptide(user));
    assertEquals(1, weather(user, END_RAIN, 0F).size());
    acknowledge(user, weather(user, RAIN_LEVEL_CHANGE, 0F).get(1));
    assertFalse(ItemProperties.wetForRiptide(user));
    acknowledge(user, weather(user, END_RAIN, 0F).get(1));
    assertTrue(ItemProperties.wetForRiptide(user));
    acknowledge(user, weather(user, BEGIN_RAIN, 1F).get(1));
    assertFalse(ItemProperties.wetForRiptide(user));
  }

  @Test
  void entityCollisionsAreScopedToTheClientLevel() throws Exception {
    withQueuedSynchronization(scheduled -> {
      User user = client(777);
      send(user, LOGIN, out -> JoinGameFixture.write(out, user.protocolVersion(), SELF));
      var connection = user.meta().connection();
      var movement = user.meta().movement();
      movement.setVerifiedLastPosition(new Position(0, 64, 0), "Test");
      Entity boat = new Entity(42, new EntityTypeData("Boat", HitboxSize.of(1.375F, 0.5625F), 0, false, 0), false);
      boat.setPosition(0, 64, 0);
      connection.enterEntity(boat);
      assertTrue(movement.collidedWithEntity());
      var respawn = WirePackets.<MutableRespawnPacket>createPlayPacket(RESPAWN, user.protocolVersion());
      respawn.setWorldKey(MinecraftKey.parse("custom:world"));
      acknowledge(user, PacketEventBus.dispatch(new PacketSendEvent(user, respawn)).get(1));
      assertTrue(movement.collidedWithEntity());
      respawn.setWorldKey(MinecraftKey.withDefaultNamespace("other_world"));
      var change = PacketEventBus.dispatch(new PacketSendEvent(user, respawn));
      assertFalse(movement.collidedWithEntity());
      connection.enterEntity(boat);
      acknowledge(user, change.get(1));
      assertTrue(movement.collidedWithEntity());
      receive(user, Client.CONFIGURATION_ACK, b -> {});
      assertFalse(movement.collidedWithEntity());
    });
  }

  @Test
  void rainIsScopedToTheClientLevel() throws Exception {
    withQueuedSynchronization(scheduled -> {
      User user = client(777);
      var respawn = WirePackets.<MutableRespawnPacket>createPlayPacket(RESPAWN, user.protocolVersion());
      acknowledge(user, PacketEventBus.dispatch(new PacketSendEvent(user, respawn)).get(1));
      acknowledge(user, weather(user, RAIN_LEVEL_CHANGE, 1F).get(1));
      acknowledge(user, PacketEventBus.dispatch(new PacketSendEvent(user, respawn)).get(1));
      assertTrue(ItemProperties.wetForRiptide(user));
      respawn.setWorldKey(MinecraftKey.withDefaultNamespace("other_world"));
      var change = PacketEventBus.dispatch(new PacketSendEvent(user, respawn));
      var rain = weather(user, RAIN_LEVEL_CHANGE, 1F);
      assertTrue(ItemProperties.wetForRiptide(user));
      acknowledge(user, change.get(1));
      assertFalse(ItemProperties.wetForRiptide(user));
      acknowledge(user, rain.get(1));
      assertTrue(ItemProperties.wetForRiptide(user));
      receive(user, Client.CONFIGURATION_ACK, b -> {});
      assertFalse(ItemProperties.wetForRiptide(user));
    });
  }

  private static List<Packet> weather(User user, GameStateChangeType type, float level) {
    return send(user, GAME_STATE_CHANGE, b -> b.writeByte(type.id()).writeFloat(level));
  }

  @Test
  void forwardsMovementWithoutSimulatingAfterAcknowledgedLethalSelfMetadata() {
    feedback.linker.linkSubscriptionsIn(new MetadataTracker());
    for (int protocol : new int[]{47, 777}) {
      User user = client(protocol);
      var movement = user.meta().movement();
      long tick = movement.currentTick();
      Position before = movement.position();
      MutableEntityMetadataPacket metadata = WirePackets.createPlayPacket(ENTITY_METADATA, protocol);
      metadata.setEntityId(SELF);
      metadata.setHealth(0);
      var sent = PacketEventBus.dispatch(new PacketSendEvent(user, metadata));
      assertFalse(user.isDead());
      assertTrue(user.isDeadOnServer());
      acknowledge(user, sent.get(1));
      assertTrue(user.isDead());

      var move = receive(user, Client.POSITION, b -> b.writeDouble(1).writeDouble(64).writeDouble(0).writeByte(0));
      assertFalse(move.isCancelled());
      assertEquals(before, movement.position());
      assertEquals(tick, movement.currentTick());
    }
  }

  @Test
  void cancelsMovementWhileRespawnHealthFeedbackIsUnacknowledged() throws Exception {
    withQueuedSynchronization(scheduled -> {
      feedback.linker.linkSubscriptionsIn(new MetadataTracker());
      feedback.linker.linkSubscriptionsIn(new PlayerVitalsTracker());
      for (int protocol : new int[]{47, 777}) {
        User user = client(protocol);
        var movement = user.meta().movement();
        Position before = movement.position();
        MutableEntityMetadataPacket death = WirePackets.createPlayPacket(ENTITY_METADATA, protocol);
        death.setEntityId(SELF);
        death.setHealth(0);
        acknowledge(user, PacketEventBus.dispatch(new PacketSendEvent(user, death)).get(1));
        assertTrue(user.isDead());
        assertTrue(user.isDeadOnServer());

        var respawn = WirePackets.<Packet>createPlayPacket(RESPAWN, protocol);
        var respawnSent = PacketEventBus.dispatch(new PacketSendEvent(user, respawn));
        // Server considers the player alive, but feedback has not been acknowledged yet.
        assertFalse(user.isDeadOnServer());
        assertTrue(user.isDead());

        var withheldMove = receive(user, Client.POSITION, b -> b.writeDouble(5).writeDouble(64).writeDouble(0).writeByte(0));
        assertTrue(withheldMove.isCancelled());
        assertEquals(before, movement.position());

        // Once the client acknowledges the respawn feedback, movement is no longer blocked by dead state.
        acknowledge(user, respawnSent.get(1));
        assertFalse(user.isDead());
        assertFalse(user.isDeadOnServer());
      }
    });
  }

  @Test
  void respawnResetsViolationsOnSendAndMovementOnAcknowledgement() throws Exception {
    withQueuedSynchronization(scheduled -> {
      for (int protocol : new int[]{47, 776}) {
        User user = client(protocol);
        var meta = user.meta();
        meta.violationLevel().physicsVelocityVL = 5;
        meta.violationLevel().physicsVL = 19;
        meta.movement().sneaking = true;
        meta.movement().baseMotionY = 3;
        var speed = MinecraftKey.withDefaultNamespace("speed");
        meta.abilities().potions().put(speed, new Effect(0, 100, false, 0));
        var packet = WirePackets.<Packet>createPlayPacket(RESPAWN, protocol);
        assertTrue(PacketEventBus.dispatch(new PacketSendEvent(user, packet, true)).isEmpty());
        assertEquals(19, meta.violationLevel().physicsVL);
        var sent = PacketEventBus.dispatch(new PacketSendEvent(user, packet));
        assertEquals(RESPAWN, sent.get(0).type());
        assertEquals(9, meta.violationLevel().physicsVL);
        assertEquals(0, meta.violationLevel().physicsVelocityVL);
        assertTrue(meta.movement().sneaking);
        assertEquals(3, meta.movement().baseMotionY);
        assertTrue(meta.abilities().potions().has(speed));
        acknowledge(user, sent.get(1));
        assertTrue(meta.abilities().potions().isEmpty());
        assertFalse(meta.movement().sneaking);
        assertEquals(0, meta.movement().baseMotionY);
        assertEquals(1, scheduled.size());
        scheduled.remove().run();
        assertTrue(meta.inventory().releaseItemNextTick);
      }
    });
  }

  @Test
  void acknowledgedRespawnKeepsSpinPoseOnlyWithEntityDataAndAlwaysStopsLocalAttack() throws Exception {
    withQueuedSynchronization(scheduled -> {
      for (byte mask : new byte[]{0, 1, 2, 3}) {
        User user = client(777);
        var movement = user.meta().movement();
        movement.autoSpinAttack = true;
        movement.setPose(Pose.SPIN_ATTACK);
        movement.setRiptideSpin(new RiptideSpin(3, movement.currentTick()));
        var packet = WirePackets.<MutableRespawnPacket>createPlayPacket(RESPAWN, user.protocolVersion());
        packet.setKeepMask(mask);
        var sent = PacketEventBus.dispatch(new PacketSendEvent(user, packet));
        assertTrue(movement.isAutoSpinAttack());
        assertNotNull(movement.riptideSpin());
        acknowledge(user, sent.get(1));
        boolean keepEntityData = (mask & 2) != 0;
        assertEquals(keepEntityData, movement.isAutoSpinAttack());
        assertEquals(keepEntityData ? Pose.SPIN_ATTACK : Pose.STANDING, movement.pose());
        assertNull(movement.riptideSpin());
        scheduled.remove().run();
      }
    });
  }

  @Test
  void acknowledgedRespawnClearsEmptyHandChargeAndRechargesOnPlayerTicks() throws Exception {
    feedback.linker.linkSubscriptionsIn(new AttackDispatcher());
    withQueuedSynchronization(scheduled -> {
      for (int protocol : new int[]{768, 769, 773, 774, 777}) {
        User user = client(protocol);
        var cooldown = user.meta().attack().attackCooldown();
        for (int tick = 0; tick < 5; tick++) cooldown.tick();
        var respawn = WirePackets.<Packet>createPlayPacket(RESPAWN, protocol);
        assertTrue(PacketEventBus.dispatch(new PacketSendEvent(user, respawn, true)).isEmpty());
        var sent = PacketEventBus.dispatch(new PacketSendEvent(user, respawn));
        assertTrue(cooldown.definitelyCharged(4.0));
        acknowledge(user, sent.get(1));
        assertEquals(0, cooldown.minimumTicksSinceLastAttack());
        assertFalse(cooldown.possiblyCharged(4.0));

        if (protocol >= 769) {
          for (int tick = 0; tick < 5; tick++) cooldown.tick();
          assertEquals(0, cooldown.minimumTicksSinceLastAttack());
          receive(user, Client.PLAYER_LOADED, out -> {});
        }
        for (int tick = 0; tick < 4; tick++) cooldown.tick();
        assertFalse(cooldown.possiblyCharged(4.0));
        cooldown.tick();
        assertTrue(cooldown.definitelyCharged(4.0));
        scheduled.remove().run();
      }
    });
  }

  private static void withQueuedSynchronization(Consumer<ArrayDeque<Runnable>> test) throws Exception {
    var executor = Synchronizer.class.getDeclaredField("synchronizationExecutor");
    executor.setAccessible(true);
    var previous = executor.get(null);
    var scheduled = new ArrayDeque<Runnable>();
    executor.set(null, (Executor) scheduled::add);
    try {
      test.accept(scheduled);
    } finally {
      executor.set(null, previous);
    }
  }

  private static User client(int protocol) {
    return client(protocol, UUID.randomUUID(), SELF);
  }

  private static User client(int protocol, UUID id, int entityId) {
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getUniqueId" -> id;
      case "getEntityId" -> entityId;
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    });
    var cache = BlockCaches.emptyCache();
    return UserFactory.createTestUserFor(player, (user, method) -> switch (method) {
      case "protocolVersion" -> protocol;
      case "blockCache" -> cache;
      default -> null;
    });
  }

  private static PacketReceiveEvent command(User user, int actionId) {
    return receive(user, ENTITY_ACTION_IN, b -> b.writeByte(SELF).writeByte(actionId).writeByte(0));
  }

  private static PacketReceiveEvent receive(User user, Client type, Consumer<ByteBuf> payload) {
    var event = new PacketReceiveEvent(user, roundTrip(SERVERBOUND, type, user.protocolVersion(), payload));
    PacketEventBus.dispatch(event);
    return event;
  }

  private static List<Packet> send(User user, Server type, Consumer<ByteBuf> payload) {
    return PacketEventBus.dispatch(new PacketSendEvent(user, roundTrip(CLIENTBOUND, type, user.protocolVersion(), payload)));
  }

  private static void acknowledge(User user, Packet marker) {
    PacketReceiveEvent reply = NativeFeedbackTestSupport.acknowledgement(user, marker);
    PacketEventBus.dispatch(reply);
    assertTrue(reply.isCancelled());
  }
}

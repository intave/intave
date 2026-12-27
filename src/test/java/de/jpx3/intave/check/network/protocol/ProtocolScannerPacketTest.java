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

import de.jpx3.intave.check.combat.Killaura;
import de.jpx3.intave.check.combat.killaura.rotation.RotationSnapHeuristic;
import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.dispatch.TestTeleportController;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.linker.OneForAll;
import de.jpx3.intave.module.tracker.player.SettingsTracker;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.immutable.ClientSettingsPacket.MainHand;
import de.jpx3.intave.packet.contract.immutable.ClientTickEndPacket;
import de.jpx3.intave.packet.contract.immutable.ClientboundPlayerRotationPacket;
import de.jpx3.intave.packet.contract.immutable.PlayerMovement;
import de.jpx3.intave.packet.contract.mutable.MutableBlockDigPacket;
import de.jpx3.intave.packet.contract.mutable.MutableClientSettingsPacket;
import de.jpx3.intave.packet.contract.mutable.MutableHeldItemSlotInPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerLookPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerMovement;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerPositionLookPacket;
import de.jpx3.intave.packet.contract.mutable.MutableUseItemOnPacket;
import de.jpx3.intave.packet.contract.mutable.MutableVehicleMovePacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.User;
import de.jpx3.intave.version.MinecraftVersion;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

import static de.jpx3.intave.check.movement.environment.MoveMetric.FLYING_PACKET_CLIENT;
import static de.jpx3.intave.packet.ConnectionState.CONFIGURATION;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.version.MinecraftVersions.VER1_8_0;
import static de.jpx3.intave.version.MinecraftVersions.VER26_3;
import static org.junit.jupiter.api.Assertions.*;

final class ProtocolScannerPacketTest extends ProtocolPacketTestBase {
  private final TestTeleportController teleports = new TestTeleportController(Runnable::run, sent -> {});

  @Test
  void correctsOnlyPlayerPitchAndForwardsValidLooksWithoutReencoding() {
    linker.linkSubscriptionsIn(new InvalidPitch(check));
    for (int protocol : new int[]{47, 776}) {
      User user = user(protocol);
      for (Client type : new Client[]{LOOK, POSITION_LOOK}) {
        for (float pitch : new float[]{90, -90, 91, -91}) {
          var look = (Packet & MutablePlayerMovement) packet(user, type);
          look.setRotation(new Rotation(23, pitch));
          var event = receive(user, type, look);
          boolean corrected = Math.abs(pitch) > 90;
          assertEquals(corrected, event.dirty());
          var rotation = ((MutablePlayerMovement) event.packet()).rotation();
          assertEquals(23f, rotation.yaw());
          assertEquals(corrected ? 0f : pitch, rotation.pitch());
        }
      }
    }
    var modern = user(776);
    MutableVehicleMovePacket vehicle = packet(modern, VEHICLE_MOVE);
    vehicle.setRotation(new Rotation(0, 91));
    assertFalse(receive(modern, VEHICLE_MOVE, vehicle).dirty());
    assertEquals(8, reports);
  }

  @Test
  void checksReleaseFaceAndPreservesTheInventoryReset() {
    User user = user(47);
    linker.linkSubscriptionsIn(new InvalidRelease(check));
    MutableBlockDigPacket dig = packet(user, BLOCK_DIG);
    dig.setAction(PlayerDigAction.RELEASE_USE_ITEM);
    dig.setBlockPosition(new BlockPosition(2, 64, 3));
    dig.setDirection(Direction.DOWN);
    receive(user, BLOCK_DIG, dig);
    dig.setDirection(Direction.NORTH);
    assertFalse(user.meta().inventory().releaseItemNextTick);
    receive(user, BLOCK_DIG, dig);
    assertTrue(user.meta().inventory().releaseItemNextTick);
    assertTrue(user.meta().inventory().lastFoodConsumptionBlockRequest > 0);
    assertEquals(1, reports);
  }

  @Test
  void legacyAirUseRequiresTheWirePositionsForEachLayout() {
    for (int protocol : new int[]{5, 47}) {
      User user = user(protocol);
      linker.linkSubscriptionsIn(new Constraints(user, check));
      MutableUseItemOnPacket use = packet(user, USE_ITEM_ON);
      use.setDirection(null);
      use.setBlockPosition(new BlockPosition(-1, protocol == 5 ? 255 : -1, -1));
      use.setHitPosition(RawVector3d.ZERO);
      int before = reports;
      assertFalse(receive(user, USE_ITEM_ON, use).isCancelled());
      use.setBlockPosition(BlockPosition.ORIGIN);
      use.setDirection(Direction.UP);
      use.setHitPosition(new RawVector3d(0.5, 1, 0.5));
      assertFalse(receive(user, USE_ITEM_ON, use).isCancelled(), "ordinary block use at the origin");
      assertEquals(before, reports);
      use.setDirection(null);
      use.setHitPosition(RawVector3d.ZERO);
      assertTrue(receive(user, USE_ITEM_ON, use).isCancelled());
      assertEquals(before + 1, reports);
    }
  }

  @Test
  void modernDirectUseDoesNotRequireBlockCoordinates() {
    for (int protocol : new int[]{107, 767, 777}) {
      User user = user(protocol);
      linker.linkSubscriptionsIn(new Constraints(user, check));
      assertFalse(receive(user, USE_ITEM).isCancelled());
      assertEquals(0, reports);
    }
  }

  @Test
  void reportsRepeatedPositiveSlots() {
    User user = user(47);
    linker.linkSubscriptionsIn(new SentSlotTwice(user, check));
    MutableHeldItemSlotInPacket slot = packet(user, HELD_ITEM_SLOT_IN);
    for (int value : new int[]{0, 0, 1, 2, 3, 4, 4}) {
      slot.setSlot(value);
      receive(user, HELD_ITEM_SLOT_IN, slot);
    }
    slot.setSlot(4);
    receive(user, HELD_ITEM_SLOT_IN, slot);
    assertEquals(2, reports);
  }

  @Test
  void moveLimitUsesClientTickEndOnALegacyServer() throws Exception {
    MinecraftVersion.setCurrent(VER1_8_0);
    User user = user(776);
    linker.linkSubscriptionsIn(new MoveTickLimit(user, check));
    linkMovementFilter();
    MutableVehicleMovePacket vehicle = packet(user, VEHICLE_MOVE);
    vehicle.setPosition(user.meta().movement().verifiedLastPosition());
    assertFalse(receive(user, VEHICLE_MOVE, vehicle).isCancelled());
    assertFalse(receive(user, FLYING).isCancelled());
    MutablePlayerPositionLookPacket stationary = packet(user, POSITION_LOOK);
    stationary.setPosition(user.meta().movement().verifiedLastPosition());
    assertTrue(receive(user, POSITION_LOOK, stationary).isCancelled());
    assertTrue(receive(user, LOOK).isCancelled());
    receive(user, CLIENT_TICK_END);
    assertFalse(receive(user, LOOK).isCancelled());
    User legacy = user(47);
    assertFalse(receive(legacy, FLYING).isCancelled());
    assertFalse(receive(legacy, FLYING).isCancelled());
    assertEquals(2, reports);
  }

  @Test
  void positionBeforeTeleportAcceptOn1_21_2And1_21_3IsNotATickMove() throws Exception {
    User user = userWithTeleportChecks(768);
    var target = new Position(1, 64, 0);
    var pending = trackServerTeleport(user, 42, target);
    teleports.beforeTeleportTransactionReceive(user, pending);
    MutablePlayerPositionLookPacket reply = packet(user, POSITION_LOOK);
    reply.setPosition(target);
    assertFalse(receive(user, POSITION_LOOK, reply).isCancelled());
    assertFalse(acknowledge(user, 42).isCancelled());
    // The same acknowledgement cannot also excuse a position packet that follows it.
    reply.setPosition(user.meta().movement().verifiedLastPosition());
    assertFalse(receive(user, POSITION_LOOK, reply).isCancelled());
    assertEquals(0, reports);
    assertTrue(receive(user, LOOK).isCancelled());
    assertEquals(1, reports);
  }

  @Test
  void positionBeforeAnUnknownOrLateTeleportAcceptStillCountsOnProtocol768() throws Exception {
    User user = userWithTeleportChecks(768);
    var target = new Position(1, 64, 0);
    teleports.beforeTeleportTransactionReceive(user, trackServerTeleport(user, 42, target));
    MutablePlayerPositionLookPacket reply = packet(user, POSITION_LOOK);
    reply.setPosition(target);
    receive(user, POSITION_LOOK, reply);
    acknowledge(user, 41);
    assertTrue(receive(user, LOOK).isCancelled());

    receive(user, CLIENT_TICK_END);
    assertFalse(receive(user, LOOK).isCancelled());
    receive(user, POSITION_LOOK, reply);
    receive(user, ARM_ANIMATION);
    assertFalse(acknowledge(user, 42).isCancelled());
    assertEquals(2, reports);
    receive(user, CLIENT_TICK_END);
    assertFalse(receive(user, LOOK).isCancelled());
  }

  @Test
  void tickEndCountsAnUnacknowledgedTeleportPositionOnProtocol768() throws Exception {
    User user = userWithTeleportChecks(768);
    var target = new Position(1, 64, 0);
    teleports.beforeTeleportTransactionReceive(user, trackServerTeleport(user, 42, target));
    assertFalse(receive(user, LOOK).isCancelled());
    MutablePlayerPositionLookPacket possibleReply = packet(user, POSITION_LOOK);
    possibleReply.setPosition(target);
    receive(user, POSITION_LOOK, possibleReply);
    assertEquals(0, reports);
    receive(user, CLIENT_TICK_END);
    assertEquals(1, reports);
    assertFalse(receive(user, LOOK).isCancelled());
  }

  @Test
  void serverTurnDuringWalkingLeavesOneRealMovementForPhysics() throws Exception {
    try (NativeFeedbackTestSupport feedback = new NativeFeedbackTestSupport()) {
      User user = userWithTeleportChecks(777);
      var movement = user.meta().movement();
      // The 26.3 client echoes /rotate immediately, then sends its usual position and look.
      var sent = PacketEventBus.dispatch(new PacketSendEvent(user,
        roundTrip(CLIENTBOUND, PacketType.Server.PLAYER_ROTATION, 777,
          b -> b.writeFloat(12).writeBoolean(false).writeFloat(0).writeBoolean(false))));
      acknowledgeFeedback(user, sent.get(0));
      MutablePlayerLookPacket reply = packet(user, LOOK);
      reply.setRotation(new Rotation(12, 0));
      var echo = receive(user, LOOK, reply);
      assertFalse(echo.isCancelled());
      assertTrue(movement.ignoresMovement((PlayerMovement) echo.packet()), "echo must not advance physics");
      assertEquals(12f, movement.rotationYaw);
      assertEquals(12f, movement.lastRotationYaw);
      acknowledgeFeedback(user, sent.get(2));

      MutablePlayerPositionLookPacket step = packet(user, POSITION_LOOK);
      step.setPosition(new Position(0, 64, 0.2));
      step.setRotation(new Rotation(12, 0));
      step.setOnGround(true);
      var move = receive(user, POSITION_LOOK, step);
      assertFalse(move.isCancelled());
      assertFalse(movement.ignoresMovement((PlayerMovement) move.packet()));
      assertEquals(0, reports);
      assertTrue(receive(user, LOOK, reply).isCancelled());
      assertEquals(1, reports);
    }
  }

  @Test
  void serverRotationReplyOn1_21_11IsNotATickMove() throws Exception {
    try (NativeFeedbackTestSupport feedback = new NativeFeedbackTestSupport()) {
      User user = userWithTeleportChecks(774);
      var sent = sendRotation(user);
      acknowledgeFeedback(user, sent.get(0));
      MutablePlayerLookPacket reply = packet(user, LOOK);
      // The client may have turned on the relative yaw axis since its last movement.
      reply.setRotation(new Rotation(56, 10));
      assertFalse(receive(user, LOOK, reply).isCancelled());
      assertFalse(receive(user, LOOK).isCancelled());
      assertEquals(0, reports);
      assertTrue(receive(user, LOOK, reply).isCancelled());
      acknowledgeFeedback(user, sent.get(2));
      assertEquals(1, reports);
    }
  }

  @Test
  void unmatchedOrExpiredRotationReplyStillCountsOn1_21_11() throws Exception {
    try (NativeFeedbackTestSupport feedback = new NativeFeedbackTestSupport()) {
      User user = userWithTeleportChecks(774);
      var sent = sendRotation(user);
      MutablePlayerLookPacket reply = packet(user, LOOK);
      reply.setRotation(new Rotation(56, 10));
      assertFalse(receive(user, LOOK, reply).isCancelled());
      assertTrue(receive(user, LOOK, reply).isCancelled(), "the first marker has not been acknowledged");
      acknowledgeFeedback(user, sent.get(0));
      acknowledgeFeedback(user, sent.get(2));

      receive(user, CLIENT_TICK_END);
      sent = sendRotation(user);
      acknowledgeFeedback(user, sent.get(0));
      assertFalse(receive(user, LOOK).isCancelled()); // Different absolute pitch.
      assertTrue(receive(user, LOOK).isCancelled());
      acknowledgeFeedback(user, sent.get(2));

      receive(user, CLIENT_TICK_END);
      sent = sendRotation(user);
      acknowledgeFeedback(user, sent.get(0));
      acknowledgeFeedback(user, sent.get(2));
      assertFalse(receive(user, LOOK, reply).isCancelled());
      assertTrue(receive(user, LOOK, reply).isCancelled());
      assertEquals(3, reports);
    }
  }

  @Test
  void onlyTheFirstLookWithReplyFlagsInsideTheSameTickCanMatchAServerTurn() throws Exception {
    try (NativeFeedbackTestSupport feedback = new NativeFeedbackTestSupport()) {
      feedback.registerCheck(check);
      User user = userWithTeleportChecks(774);
      MutablePlayerLookPacket reply = packet(user, LOOK);
      reply.setRotation(new Rotation(56, 10));
      for (boolean ground : new boolean[]{true, false}) {
        var sent = sendRotation(user);
        acknowledgeFeedback(user, sent.get(0));
        MutablePlayerLookPacket look = packet(user, LOOK);
        look.setRotation(reply.rotation());
        look.setOnGround(ground);
        look.setHorizontalCollision(!ground);
        assertFalse(receive(user, LOOK, look).isCancelled());
        assertTrue(receive(user, LOOK, reply).isCancelled(), "a nonmatching look consumes the pending reply");
        acknowledgeFeedback(user, sent.get(2));
        receive(user, CLIENT_TICK_END);
      }

      var sent = sendRotation(user);
      acknowledgeFeedback(user, sent.get(0));
      MutablePlayerPositionLookPacket step = packet(user, POSITION_LOOK);
      step.setPosition(new Position(0, 64, 0.2));
      step.setRotation(reply.rotation());
      assertFalse(receive(user, POSITION_LOOK, step).isCancelled());
      assertTrue(receive(user, LOOK, reply).isCancelled(), "a position update is never a rotation echo");
      acknowledgeFeedback(user, sent.get(2));
      receive(user, CLIENT_TICK_END);

      sent = sendRotation(user);
      acknowledgeFeedback(user, sent.get(0));
      receive(user, CLIENT_TICK_END);
      assertFalse(receive(user, LOOK, reply).isCancelled());
      assertTrue(receive(user, LOOK, reply).isCancelled(), "a server turn cannot exempt a look in a later tick");
      assertEquals(4, reports);
      acknowledgeFeedback(user, sent.get(2));
      assertEquals(5, reports, "the final acknowledgement also reports the split rotation bundle");
    }
  }

  @Test
  void acknowledgedServerTurnsAreNotCombatSnaps() throws Exception {
    try (NativeFeedbackTestSupport feedback = new NativeFeedbackTestSupport()) {
      User user = userWithTeleportChecks(777);
      var parent = (Killaura) sun.reflect.ReflectionFactory.getReflectionFactory()
        .newConstructorForSerialization(Killaura.class, Object.class.getConstructor()).newInstance();
      field(Killaura.class, "classicViolationLevelMap").set(parent, Map.of());
      var snap = new RotationSnapHeuristic(parent);
      linker.linkSubscriptionsIn(snap);
      var movement = user.meta().movement();
      movement.setPast(de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT, 100);
      for (int i = 0; i < 12; i++) {
        receive(user, LOOK);
        receive(user, CLIENT_TICK_END);
      }
      // Alternating /rotate commands across the north boundary while mining.
      for (boolean serverTurn : new boolean[]{true, false}) {
        for (float yaw : new float[]{-179, 179}) {
          var sent = serverTurn ? PacketEventBus.dispatch(new PacketSendEvent(user,
            roundTrip(CLIENTBOUND, PacketType.Server.PLAYER_ROTATION, user.protocolVersion(),
              b -> b.writeFloat(yaw).writeBoolean(false).writeFloat(0).writeBoolean(false)))) : List.<Packet>of();
          if (serverTurn) acknowledgeFeedback(user, sent.get(0));
          movement.lastRotationYaw = -yaw;
          movement.rotationYaw = yaw;
          MutablePlayerLookPacket reply = packet(user, LOOK);
          reply.setRotation(new Rotation(yaw, 0));
          assertFalse(receive(user, LOOK, reply).isCancelled());
          if (serverTurn) acknowledgeFeedback(user, sent.get(2));
          receive(user, CLIENT_TICK_END);
          receive(user, PUNCH);
          movement.lastRotationYaw = yaw;
          receive(user, LOOK, reply);
          receive(user, CLIENT_TICK_END);
        }
        assertEquals(serverTurn ? 0 : 1, reports);
      }
    }
  }

  private static List<Packet> sendRotation(User user) {
    var rotation = roundTrip(CLIENTBOUND, PacketType.Server.PLAYER_ROTATION, user.protocolVersion(),
      b -> b.writeFloat(45).writeBoolean(true).writeFloat(10).writeBoolean(false));
    return PacketEventBus.dispatch(new PacketSendEvent(user, rotation));
  }

  private void acknowledgeFeedback(User user, Packet marker) {
    var reply = NativeFeedbackTestSupport.acknowledgement(user, marker);
    receive(user, reply.packetId(), reply.packet());
  }

  @Test
  void boatExitReplyDoesNotCountAsMovementOnProtocol774() throws Exception {
    checkBoatExitReply(774);
  }

  @Test
  void boatExitReplyDoesNotCountAsMovementOnProtocol776() throws Exception {
    checkBoatExitReply(776);
  }

  private void checkBoatExitReply(int protocol) throws Exception {
    MinecraftVersion.setCurrent(new MinecraftVersion("1.21.11"));
    User user = userWithTeleportChecks(protocol);

    var movement = user.meta().movement();
    var seat = new Position(0, 64, 0);
    var shore = new Position(1, 65, 0);
    movement.setVerifiedLastPosition(seat, "boat seat");
    var pending = trackServerTeleport(user, 42, shore);
    teleports.beforeTeleportTransactionReceive(user, pending);

    MutablePlayerPositionLookPacket reply = packet(user, POSITION_LOOK);
    reply.setPosition(seat);
    reply.setRotation(Rotation.zero());
    assertFalse(acknowledge(user, 42).isCancelled());
    receive(user, POSITION_LOOK, reply);
    assertFalse(receive(user, LOOK).isCancelled(), "The rider look is the first tick movement");
    assertEquals(0, reports);
    assertSame(pending, movement.pendingTeleports.get().peekFirst());
    assertFalse(pending.wasAccepted());
    assertEquals(seat, movement.verifiedLastPosition());

    // The native server already received this ID. The retry still has its own reply.
    teleports.afterTeleportTransactionReceive(user, pending);
    var retry = movement.pendingTeleports.get().getFirst();
    assertNotSame(pending, retry);
    assertEquals(pending.id(), retry.id());
    teleports.beforeTeleportTransactionReceive(user, retry);
    assertTrue(acknowledge(user, 42).isCancelled());
    receive(user, POSITION_LOOK, reply);
    assertEquals(0, reports);
    assertFalse(retry.wasAccepted());

    // Repeating the acknowledgement cannot exempt a second movement for this transmission.
    assertTrue(acknowledge(user, 42).isCancelled());
    assertTrue(receive(user, POSITION_LOOK, reply).isCancelled());
    assertEquals(1, reports);
    receive(user, CLIENT_TICK_END);
    teleports.afterTeleportTransactionReceive(user, retry);
    var finalRetry = movement.pendingTeleports.get().getFirst();
    teleports.beforeTeleportTransactionReceive(user, finalRetry);
    assertTrue(acknowledge(user, 42).isCancelled());
    reply.setPosition(shore);
    assertFalse(receive(user, POSITION_LOOK, reply).isCancelled());
    assertTrue(finalRetry.wasAccepted());
    assertTrue(movement.pendingTeleports.get().isEmpty());
    assertEquals(shore, movement.verifiedLastPosition());
  }

  @Test
  void lateOriginalReplyKeepsItsOwnWindowAfterResend() throws Exception {
    User user = userWithTeleportChecks(774);
    var movement = user.meta().movement();
    var original = trackServerTeleport(user, 42, new Position(1, 65, 0));
    teleports.onResendTimeout(user);
    var retry = movement.pendingTeleports.get().getFirst();
    assertNotSame(original, retry);

    MutablePlayerPositionLookPacket seat = packet(user, POSITION_LOOK);
    seat.setPosition(movement.verifiedLastPosition());
    assertFalse(receive(user, LOOK).isCancelled());
    teleports.beforeTeleportTransactionReceive(user, original);
    assertFalse(acknowledge(user, 42).isCancelled());
    assertFalse(receive(user, POSITION_LOOK, seat).isCancelled());
    teleports.afterTeleportTransactionReceive(user, original);
    teleports.beforeTeleportTransactionReceive(user, retry);
    assertTrue(acknowledge(user, 42).isCancelled());
    assertFalse(receive(user, POSITION_LOOK, seat).isCancelled());
    assertSame(retry, movement.pendingTeleports.get().peekFirst());
    assertFalse(retry.wasAccepted());
    assertEquals(0, reports);
  }

  @Test
  void unrelatedOrDelayedPositionLookStillCounts() throws Exception {
    User user = userWithTeleportChecks(776);
    var target = new Position(1, 65, 0);
    teleports.beforeTeleportTransactionReceive(user, trackServerTeleport(user, 42, target));
    MutablePlayerPositionLookPacket seat = packet(user, POSITION_LOOK);
    seat.setPosition(user.meta().movement().verifiedLastPosition());
    assertFalse(receive(user, LOOK).isCancelled());
    acknowledge(user, 41);
    assertTrue(receive(user, POSITION_LOOK, seat).isCancelled());

    acknowledge(user, 42);
    assertFalse(receive(user, POSITION_LOOK, seat).isCancelled());
    teleports.beforeTeleportTransactionReceive(user, trackServerTeleport(user, 43, target));
    acknowledge(user, 43);
    receive(user, CLIENT_TICK_END);
    assertFalse(receive(user, LOOK).isCancelled());
    assertTrue(receive(user, POSITION_LOOK, seat).isCancelled());
    assertEquals(2, reports);
  }

  private User userWithTeleportChecks(int protocol) throws Exception {
    User user = user(protocol);
    linker.linkSubscriptionsIn(new MoveTickLimit(user, check));
    linker.linkSubscriptionsIn(teleports);
    linkMovementFilter();
    return user;
  }

  private static Teleport trackServerTeleport(User user, int id, Position destination) {
    var movement = user.meta().movement();
    var teleport = new Teleport(movement.teleportSequence++, OptionalInt.of(id),
      PositionMoveRotation.withoutRotation(destination, Motion.newEmpty()), EnumSet.noneOf(Relative.class));
    movement.expectServerTeleport(teleport.id());
    movement.trackTeleport(teleport);
    return teleport;
  }

  @Test
  void itemUsePositionLookIsIgnoredEvenWhenNoClickFollows() throws Exception {
    linkMovementFilter();
    var user = user(766);
    var movement = user.meta().movement();
    var position = new Position(0, 64, 0);
    movement.setVerifiedLastPosition(position, "test");
    MutablePlayerPositionLookPacket sync = packet(user, POSITION_LOOK);
    sync.setPosition(position);
    sync.setRotation(new Rotation(15, 30));
    var event = receive(user, POSITION_LOOK, sync);
    assertFalse(event.isCancelled());
    MutablePlayerMovement decoded = (MutablePlayerMovement) event.packet();
    assertTrue(movement.ignoresMovement(decoded));
    assertFalse(movement.countsAsClientTick(decoded));
    assertEquals(new Rotation(15, 30), movement.interactionFacing());
    assertEquals(0, movement.rotationYaw);
    var next = receive(user, LOOK);
    assertTrue(movement.countsAsClientTick((MutablePlayerMovement) next.packet()));
    MinecraftVersion.setCurrent(VER1_8_0);
    assertTrue(receive(user, POSITION_LOOK, sync).isCancelled());
  }

  @Test
  void itemUseMovementSyncIsSpecificToTheClientPacketLayout() {
    for (int protocol : new int[]{754, 755, 766, 767, 768, 776}) {
      assertEquals(protocol >= 755 && protocol < 767, user(protocol).meta().protocol().useItemMovementPacket());
    }
  }

  private void linkMovementFilter() throws Exception {
    var dispatcher = new MovementDispatcher();
    field(MovementDispatcher.class, "teleportController").set(dispatcher, teleports);
    linker.linkSubscription(new OneForAll<>(dispatcher), MovementDispatcher.class.getMethod(
      "sentRotation", User.class, ClientboundPlayerRotationPacket.class, PacketSendEvent.class));
    linker.linkSubscription(new OneForAll<>(dispatcher), MovementDispatcher.class.getMethod(
      "classifyMovement", User.class, PlayerMovement.class, PacketReceiveEvent.class));
    linker.linkSubscription(new OneForAll<>(dispatcher), MovementDispatcher.class.getMethod(
      "filterMovement", User.class, MutablePlayerMovement.class, Cancellable.class));
    linker.linkSubscription(new OneForAll<>(dispatcher), MovementDispatcher.class.getMethod(
      "receiveClientTickEnd", User.class, ClientTickEndPacket.class));
  }

  @Test
  void checksMovingClientsSettingsAcrossServerVersions() throws Exception {
    linker.linkSubscriptionsIn(new SkinBlinker(check));
    linker.linkSubscriptionsIn(new SettingsTracker());
    for (MinecraftVersion version : new MinecraftVersion[]{VER1_8_0, VER26_3}) {
      MinecraftVersion.setCurrent(version);
      for (int protocol : new int[]{47, 762, 777}) {
        var user = user(protocol);
        var movement = user.meta().movement();
        field(movement.getClass(), "motionX").setDouble(movement, 0.2);
        movement.keyForward = 1;
        movement.setPast(FLYING_PACKET_CLIENT, 3);
        MutableClientSettingsPacket settings = packet(user, SETTINGS);
        if (settings.hasMainHand()) {
          assertFalse(receive(user, SETTINGS, settings).isCancelled());
          settings.setMainHand(MainHand.LEFT);
          assertFalse(receive(user, SETTINGS, settings).isCancelled());
        }
        assertTrue(receive(user, SETTINGS, settings).isCancelled(), () -> "client " + protocol + ", server " + version);
      }
    }
  }

  @Test
  void settingsCancellationRespectsMainHandChangesWebsAndConfiguration() throws Exception {
    var user = user(764);
    linker.linkSubscriptionsIn(new SkinBlinker(check));
    linker.linkSubscriptionsIn(new SettingsTracker());
    var movement = user.meta().movement();
    field(movement.getClass(), "motionX").setDouble(movement, 0.2);
    movement.keyForward = 1;
    MutableClientSettingsPacket settings = packet(user, SETTINGS);
    field(Binding.class, "connectionState").set(binding, CONFIGURATION);
    settings.setMainHand(MainHand.LEFT);
    assertFalse(receive(user, SETTINGS, settings).isCancelled());
    field(Binding.class, "connectionState").set(binding, PLAY);
    assertTrue(receive(user, SETTINGS, settings).isCancelled());
    settings.setMainHand(MainHand.RIGHT);
    assertFalse(receive(user, SETTINGS, settings).isCancelled());
    assertTrue(receive(user, SETTINGS, settings).isCancelled());
    movement.inWeb = true;
    assertFalse(receive(user, SETTINGS, settings).isCancelled());
  }
}

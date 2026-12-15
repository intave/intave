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

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.module.linker.OneForAll;
import de.jpx3.intave.module.linker.packet.PacketEventSubscriber;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;
import de.jpx3.intave.packet.contract.immutable.PlayerMovement;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerMovement;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerPositionLookPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.*;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import org.bukkit.Location;
import org.bukkit.event.Cancellable;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.OptionalInt;

import static de.jpx3.intave.check.movement.environment.MoveMetric.LONG_TELEPORT;
import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.packet.contract.PacketType.Client.POSITION_LOOK;
import static org.junit.jupiter.api.Assertions.*;

class TeleportConfirmationTest {
  private static final int[] ACKNOWLEDGEMENT_FORMATS = {47, 774, ProtocolMetadata.VER_26_3};
  private static final Position TARGET = new Position(100, 70, 0);
  private final TestTeleportController controller = new TestTeleportController(Runnable::run, Teleport::allow);
  private User user;
  private MovementMetadata movement;

  private void setup(int protocolVersion) {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    user = UserFactory.createFallback();
    user.meta().protocol().setProtocolVersion(protocolVersion);
    movement = user.meta().movement();
    movement.setVerifiedLastPosition(new Position(0, 64, 0), "test baseline");
    movement.setBaseMotion(Motion.newEmpty());
    movement.setLastRotation(0, 0);
    movement.setRotation(60, 10);
    movement.setPast(TELEPORT, 100);
    movement.setPast(LONG_TELEPORT, 100);
  }

  @Test
  void confirmationResetsTeleportMetricsAndRotationBaseline() {
    for (int protocolVersion : ACKNOWLEDGEMENT_FORMATS) {
      setup(protocolVersion);
      controller.teleport(user, PositionMoveRotation.withoutMotion(TARGET, new Rotation(270, 20)), EnumSet.noneOf(Relative.class));
      confirm(new Rotation(270, 20));
      assertEquals(0, movement.ticksPast(TELEPORT));
      assertEquals(0, movement.ticksPast(LONG_TELEPORT));
      // The server-induced turn must not show up as a rotation delta
      assertEquals(new Rotation(270, 20), movement.rotation());
      assertEquals(new Rotation(270, 20), movement.lastRotation());
    }
  }

  @Test
  void relativeCorrectionKeepsTheClientsView() {
    for (int protocolVersion : ACKNOWLEDGEMENT_FORMATS) {
      setup(protocolVersion);
      controller.movementCorrection(user, PositionMoveRotation.withoutRotation(TARGET, Motion.newEmpty()));
      // The client kept turning while the correction was in flight
      confirm(new Rotation(75, 15));
      assertEquals(new Rotation(75, 15), movement.rotation());
      assertEquals(new Rotation(75, 15), movement.lastRotation());
    }
  }

  @Test
  void combinedAcceptUnlocksMovementOn26_4() {
    setup(ProtocolMetadata.VER_26_4);
    controller.movementCorrection(user, PositionMoveRotation.withoutRotation(TARGET, Motion.newEmpty()));
    Teleport correction = movement.pendingTeleports.get().getFirst();
    assertFalse(controller.forwardMovementPackets(user));

    Rotation view = new Rotation(90, 15);
    controller.receiveTeleportAccept(user, correction.id().getAsInt(), new PositionAndRotation(TARGET, view));
    controller.afterTeleportTransactionReceive(user, correction);

    assertTrue(correction.wasAccepted());
    assertTrue(controller.forwardMovementPackets(user));
    assertEquals(TARGET, movement.verifiedLastPosition());
    assertEquals(view, movement.rotation());
  }

  @Test
  void confirmingMovementPacketDoesNotAgeTeleportMetric() {
    setup(774);
    controller.teleport(user, PositionMoveRotation.withoutMotion(TARGET, new Rotation(270, 20)), EnumSet.noneOf(Relative.class));
    confirm(new Rotation(270, 20));
    assertEquals(0, movement.ticksPast(TELEPORT));
    movement.tickComplete(true, true, true);
    assertEquals(1, movement.ticksPast(TELEPORT));
  }

  @Test
  void aConfirmationAtTheCurrentPositionWinsOverItemUseSync() throws Exception {
    verifyConfirmation(766, false);
  }

  @Test
  void legacyClientEchoesTheTeleportGroundFlag() throws Exception {
    verifyConfirmation(5, true);
    verifyConfirmation(5, false);
  }

  private void verifyConfirmation(int protocol, boolean grounded) throws Exception {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_8_0);
    var world = FakeWorldFactory.createWorld((method, args) -> null);
    var player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      case "isDead" -> false;
      default -> null;
    });
    User user = UserFactory.createTestUserFor(player, protocol);
    var movement = user.meta().movement();
    var target = new Position(0, 64, 0);
    movement.setVerifiedLastPosition(target, "test");
    var teleport = new Teleport(1, protocol == 5 ? OptionalInt.empty() : OptionalInt.of(7),
      PositionMoveRotation.withoutMotion(target, Rotation.zero()), EnumSet.noneOf(Relative.class));
    if (protocol == 5) teleport.setSimulatedOnGround(grounded);
    teleport.allow();
    movement.pendingTeleports.get().add(teleport);
    movement.sentTeleportIdBefore = protocol != 5;
    movement.lastTeleportAcceptId = 7;

    if (protocol == 5) {
      assertFalse(controller.confirmTeleport(user, target, Rotation.zero(), !grounded));
      assertFalse(controller.confirmTeleport(user, target.add(1, 0, 0), Rotation.zero(), grounded));
    }
    var dispatcher = new MovementDispatcher();
    var field = MovementDispatcher.class.getDeclaredField("teleportController");
    field.setAccessible(true);
    field.set(dispatcher, controller);
    var linker = new PacketPerfectSubscriptionLinker();
    try {
      var provider = new OneForAll<MovementDispatcher, PacketEventSubscriber, User>(dispatcher);
      linker.linkSubscription(provider, MovementDispatcher.class.getMethod("filterMovement", User.class, MutablePlayerMovement.class, Cancellable.class));
      linker.linkSubscription(provider, MovementDispatcher.class.getMethod("classifyMovement", User.class, PlayerMovement.class, PacketReceiveEvent.class));
      MutablePlayerPositionLookPacket packet = WirePackets.createPlayPacket(POSITION_LOOK, protocol);
      packet.setOnGround(grounded);
      packet.setPosition(target);
      packet.setRotation(new Rotation(20, 10));
      var event = new PacketReceiveEvent(user, packet);
      long tick = movement.currentTick();
      PacketEventBus.dispatch(event);
      assertFalse(event.isCancelled());
      assertTrue(teleport.wasAccepted());
      assertTrue(movement.pendingTeleports.get().isEmpty());
      assertEquals(new Rotation(20, 10), movement.lastRotation());
      assertFalse(movement.countsAsClientTick(packet));
      assertEquals(tick, movement.currentTick());
    } finally {
      linker.disable();
    }
  }

  @Test
  void rejectsNonFiniteYawInCombinedAccept() {
    for (float yaw : new float[] {Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
      assertRejectedCombinedAccept(new PositionAndRotation(TARGET, new Rotation(yaw, 20)));
    }
  }

  @Test
  void rejectsNonFinitePitchInCombinedAccept() {
    for (float pitch : new float[] {Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
      assertRejectedCombinedAccept(new PositionAndRotation(TARGET, new Rotation(90, pitch)));
    }
  }

  @Test
  void rejectsNonFinitePositionInCombinedAccept() {
    for (double coordinate : new double[] {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
      assertRejectedCombinedAccept(new PositionAndRotation(coordinate, TARGET.getY(), TARGET.getZ(), 90, 20));
      assertRejectedCombinedAccept(new PositionAndRotation(TARGET.getX(), coordinate, TARGET.getZ(), 90, 20));
      assertRejectedCombinedAccept(new PositionAndRotation(TARGET.getX(), TARGET.getY(), coordinate, 90, 20));
    }
  }

  private void assertRejectedCombinedAccept(PositionAndRotation acceptedState) {
    setup(ProtocolMetadata.VER_26_3);
    Position previousPosition = movement.verifiedLastPosition();
    int previousTeleportId = movement.lastTeleportAcceptId;
    controller.movementCorrection(user, PositionMoveRotation.withoutRotation(TARGET, Motion.newEmpty()));
    Teleport pending = movement.pendingTeleports.get().peekFirst();

    controller.receiveTeleportAccept(user, pending.id().getAsInt(), acceptedState);

    assertFalse(pending.wasAccepted(), acceptedState.toString());
    assertSame(pending, movement.pendingTeleports.get().peekFirst());
    assertTrue(movement.inRecovery);
    assertFalse(movement.sentTeleportIdBefore);
    assertEquals(previousTeleportId, movement.lastTeleportAcceptId);
    assertEquals(previousPosition, movement.verifiedLastPosition());
    assertEquals(new Rotation(60, 10), movement.rotation());
    assertEquals(Rotation.zero(), movement.lastRotation());
    assertEquals(100, movement.ticksPast(TELEPORT));
    assertEquals(100, movement.ticksPast(LONG_TELEPORT));

    // A malformed response must leave the pending correction available to confirm.
    confirm(new Rotation(75, 15));
    assertFalse(movement.inRecovery);
    assertEquals(new Rotation(75, 15), movement.rotation());
    assertEquals(new Rotation(75, 15), movement.lastRotation());
    assertEquals(0, movement.ticksPast(TELEPORT));
    assertEquals(0, movement.ticksPast(LONG_TELEPORT));
  }

  @Test
  void twentyBlockTeleportDoesNotResetLongTeleportMetric() {
    setup(ProtocolMetadata.VER_26_3);
    Position nearby = new Position(20, 70, 0);
    controller.teleport(user, PositionMoveRotation.withoutMotion(nearby, Rotation.zero()), EnumSet.noneOf(Relative.class));
    Teleport pending = movement.pendingTeleports.get().peekFirst();
    controller.receiveTeleportAccept(user, pending.id().getAsInt(), new PositionAndRotation(nearby, Rotation.zero()));
    assertTrue(pending.wasAccepted());
    assertEquals(0, movement.ticksPast(TELEPORT));
    assertEquals(100, movement.ticksPast(LONG_TELEPORT));
  }

  @Test
  void mismatchedAcknowledgementDoesNotResetMetricsOrRotation() {
    setup(ProtocolMetadata.VER_26_3);
    controller.teleport(user, PositionMoveRotation.withoutMotion(TARGET, Rotation.zero()), EnumSet.noneOf(Relative.class));
    Teleport pending = movement.pendingTeleports.get().peekFirst();
    controller.receiveTeleportAccept(user, pending.id().getAsInt() + 1, new PositionAndRotation(TARGET, Rotation.zero()));
    assertFalse(pending.wasAccepted());
    assertSame(pending, movement.pendingTeleports.get().peekFirst());
    assertEquals(100, movement.ticksPast(TELEPORT));
    assertEquals(100, movement.ticksPast(LONG_TELEPORT));
    assertEquals(new Rotation(60, 10), movement.rotation());
  }

  @Test
  void idOnlyAcknowledgementStillWaitsForMovementConfirmation() {
    // Older server runtimes may expose only the ID, even for translated modern clients.
    for (int protocolVersion : new int[] {774, ProtocolMetadata.VER_26_3}) {
      setup(protocolVersion);
      controller.teleport(user, PositionMoveRotation.withoutMotion(TARGET, Rotation.zero()), EnumSet.noneOf(Relative.class));
      Teleport pending = movement.pendingTeleports.get().peekFirst();
      controller.receiveTeleportAccept(user, pending.id().getAsInt(), null);
      assertFalse(pending.wasAccepted());
      assertSame(pending, movement.pendingTeleports.get().peekFirst());
      assertTrue(movement.sentTeleportIdBefore);
      assertEquals(pending.id().getAsInt(), movement.lastTeleportAcceptId);
      assertTrue(controller.confirmTeleport(user, TARGET, Rotation.zero()));
      assertTrue(movement.pendingTeleports.get().isEmpty());
    }
  }

  private void confirm(Rotation rotation) {
    Teleport pending = movement.pendingTeleports.get().peekFirst();
    int id = pending.id().orElse(0);
    if (user.meta().protocol().teleportAcceptIncludesPositionAndRotation()) {
      controller.receiveTeleportAccept(user, id,
        new PositionAndRotation(TARGET.getX(), TARGET.getY(), TARGET.getZ(), rotation.yaw(), rotation.pitch()));
    } else {
      movement.sentTeleportIdBefore = true;
      movement.lastTeleportAcceptId = id;
      assertTrue(controller.confirmTeleport(user, TARGET, rotation));
    }
    assertTrue(movement.pendingTeleports.get().isEmpty());
  }
}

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

package de.jpx3.intave.check.network.protocol;

import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.check.interaction.InteractionTestSupport;
import de.jpx3.intave.check.movement.Movement;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.dispatch.MovementDispatcherTestSupport;
import de.jpx3.intave.module.dispatch.TestTeleportController;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.linker.OneForAll;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.entity.EntityTracker;
import de.jpx3.intave.module.tracker.player.AbilityTracker;
import de.jpx3.intave.module.tracker.player.SettingsTracker;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.immutable.AbilityInPacket;
import de.jpx3.intave.packet.contract.immutable.ClientSettingsPacket;
import de.jpx3.intave.packet.contract.immutable.PlayerInputPacket;
import de.jpx3.intave.packet.contract.immutable.PlayerMovement;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerMovement;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.HitboxSize;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.version.MinecraftVersion;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.function.ThrowingConsumer;

import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.check.movement.environment.MoveMetric.VEHICLE_DETACHMENT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.contract.PacketType.Server.ATTACH_ENTITY;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.version.MinecraftVersions.VER1_13_0;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;
import static org.junit.jupiter.api.Assertions.*;

final class LegacyMovementScenarios extends LegacyPacketScenarios {
  static DynamicTest movement(String setting, ThrowingConsumer<LegacyMovementScenarios> test) {
    return scenario(setting, LegacyMovementScenarios::new, test);
  }

  @Override
  BlockCache worldBlocks() {
    return STONE_FLOOR;
  }

  private void linkMovementFilters() throws ReflectiveOperationException {
    var dispatcher = new MovementDispatcher();
    var teleports = new TestTeleportController(Runnable::run, sent -> {});
    field(MovementDispatcher.class, "teleportController").set(dispatcher, teleports);
    field(MovementDispatcher.class, "physicsCheck").set(dispatcher, enabledCheck(Movement.class));
    linker.linkSubscription(new OneForAll<>(dispatcher), MovementDispatcher.class.getMethod(
      "classifyMovement", User.class, PlayerMovement.class, PacketReceiveEvent.class));
    linker.linkSubscription(new OneForAll<>(dispatcher), MovementDispatcher.class.getMethod(
      "filterMovement", User.class, MutablePlayerMovement.class, Cancellable.class));
    linker.linkSubscription(new OneForAll<>(dispatcher), MovementDispatcher.class.getMethod(
      "receiveFinalMovement", User.class, MutablePlayerMovement.class, Cancellable.class));
  }

  void invalidPosition(Client layout, Position destination) throws ReflectiveOperationException {
    linkMovementFilters();
    assertFalse(move(layout, new Position(0.5, 64, 0.5), true).isCancelled());
    assertClean();
    assertTrue(move(layout, destination, false).isCancelled(), "invalid position " + destination);
  }

  void settingsWhileMoving(int viewDistance, boolean chatColors) {
    linker.linkSubscriptionsIn(new SettingsTracker());
    ClientSettingsPacket settings = roundTrip(SERVERBOUND, SETTINGS, VER_1_8, out -> {
      VARINT_STRING.encode(out, "de_DE");
      out.writeByte(viewDistance).writeByte(0).writeBoolean(chatColors).writeByte(127);
    });
    // Neither the locale nor a legal view distance is suspicious on its own.
    assertFalse(receive(client, SETTINGS, settings).isCancelled());
    assertEquals("de_DE", client.meta().protocol().reportedLocale());
    assertClean();
    confirmWalking(1, 0, false);
    assertDetected(receive(client, SETTINGS, settings).isCancelled(), "a settings update during confirmed walking");
  }

  void landing(Client layout) throws ReflectiveOperationException {
    linkMovementFilters();
    var movement = client.meta().movement();
    movement.setPosition(0.5, 64.25, 0.5);
    movement.setVerifiedLastPosition(movement.position(), "before landing");
    movement.setOnGround(false);
    assertFalse(move(layout, movement.position(), false).isCancelled());
    assertClean();
    movement.updateMovement(0.5, 64, 0.5, 0, 0, true, false);
    movement.setOnGround(true);
    assertEquals(-0.25, movement.offsetMotionY());
    assertGroundCorrected(layout, movement.position(), true);
    assertClean();
  }

  void alternatingGround(Client layout) throws ReflectiveOperationException {
    linkMovementFilters();
    var movement = client.meta().movement();
    movement.setOnGround(true);
    var floor = movement.position();
    var offset = new Position(0.5, 64.00005, 0.5);
    assertFalse(move(layout, floor, true).isCancelled());
    assertClean();
    for (int cycle = 0; cycle < 4; cycle++) {
      movement.updateMovement(0.5, 64.00005, 0.5, 0, 0, true, false);
      assertGroundCorrected(layout, offset, true);
      movement.updateMovement(0.5, 64, 0.5, 0, 0, true, false);
      assertGroundUnchanged(layout, floor, true);
    }
    assertClean();
  }

  // This is the final packet filter. The physics step has already supplied the actual ground state.
  void groundFlag(Client layout, boolean grounded, float fallDistance) throws ReflectiveOperationException {
    linkMovementFilters();
    var movement = client.meta().movement();
    if (!grounded) {
      movement.setPosition(0.5, 70, 0.5);
      movement.setLastPosition(0.5, 70, 0.5);
      movement.setVerifiedLastPosition(movement.position(), "mid-fall");
    }
    movement.setOnGround(grounded);
    movement.artificialFallDistance = fallDistance;
    var position = movement.position();
    assertGroundUnchanged(layout, position, grounded);
    assertClean();
    for (int tick = 0; tick < 4; tick++) {
      assertGroundCorrected(layout, position, grounded);
    }
    if (grounded) {
      assertClean();
    } else {
      assertTrue(reports > 0, "claiming a landing mid-fall must still report");
    }
  }

  private void assertGroundCorrected(Client layout, Position position, boolean actual) {
    var event = move(layout, position, !actual);
    assertFalse(event.isCancelled());
    assertTrue(event.dirty(), "contradictory ground flag on " + layout);
    assertEquals(actual, assertInstanceOf(PlayerMovement.class, event.packet()).onGround());
  }

  private void assertGroundUnchanged(Client layout, Position position, boolean grounded) {
    var event = move(layout, position, grounded);
    assertFalse(event.isCancelled());
    assertFalse(event.dirty());
    assertEquals(grounded, assertInstanceOf(PlayerMovement.class, event.packet()).onGround());
  }

  void uncertainFooting() throws ReflectiveOperationException {
    linkMovementFilters();
    var movement = client.meta().movement();
    movement.setOnGround(true);
    var floor = movement.position();
    movement.setPosition(0.5, 64.02, 0.5);
    assertGroundUnchanged(POSITION, movement.position(), false);
    movement.setPosition(floor);
    movement.setPast(TELEPORT, 0);
    assertGroundUnchanged(FLYING, floor, false);
    movement.setPast(TELEPORT, 100);
    movement.step = true;
    assertGroundUnchanged(FLYING, floor, false);
    movement.step = false;
    movement.pistonMotionToleranceRemaining = 1;
    assertGroundUnchanged(FLYING, floor, false);
    movement.pistonMotionToleranceRemaining = 0;
    movement.shulkerYToleranceRemaining = 1;
    assertGroundUnchanged(FLYING, floor, false);
    movement.shulkerYToleranceRemaining = 0;
    movement.inRespawnScreen = true;
    assertGroundUnchanged(FLYING, floor, false);
    movement.inRespawnScreen = false;
    movement.setFlying(true);
    assertGroundUnchanged(FLYING, floor, false);
    movement.setFlying(false);
    assertGroundCorrected(FLYING, floor, true);
    movement.setOnGround(false);
    assertGroundUnchanged(FLYING, floor, true);
    assertClean();
  }

  void ledgeUncertainty() throws ReflectiveOperationException {
    linkMovementFilters();
    var movement = client.meta().movement();
    movement.setOnGround(true);
    // The test plane ends at x=256. A positionless tick can hide 0.03 blocks of travel.
    double edge = 256 + movement.widthRounded();
    movement.setPosition(edge - 0.02, 64, 0.5);
    movement.setVerifiedLastPosition(movement.position(), "on the edge");
    assertGroundUnchanged(FLYING, movement.position(), false);
    movement.setPosition(edge - 0.04, 64, 0.5);
    movement.setVerifiedLastPosition(movement.position(), "inside the edge");
    assertGroundCorrected(FLYING, movement.position(), true);
    assertClean();
  }

  void simulatedGroundFlags() throws ReflectiveOperationException {
    var movement = client.meta().movement();
    var floor = movement.position();
    client.meta().connection().pendingClientChunkLoad(0, 0).run();
    try (var dispatcher = new MovementDispatcherTestSupport()) {
      MinecraftVersion.setCurrent(VER1_13_0);
      dispatcher.link(new InteractionTestSupport().interaction);
      movement.setOnGround(true);
      assertGroundUnchanged(POSITION, floor, true);
      assertGroundUnchanged(FLYING, floor, true);
      assertGroundCorrected(FLYING, floor, true);
      assertGroundCorrected(POSITION, new Position(0.5, 64.00005, 0.5), true);
      assertGroundUnchanged(POSITION, floor, true);
      assertGroundUnchanged(POSITION, new Position(0.5, 64 + (double) 0.42F, 0.5), false);
      assertClean();
    }
  }

  private void startFall(MovementDispatcherTestSupport dispatcher) throws ReflectiveOperationException {
    MinecraftVersion.setCurrent(VER1_13_0);
    dispatcher.link(new InteractionTestSupport().interaction);
    client.meta().connection().pendingClientChunkLoad(0, 0).run();
    var movement = client.meta().movement();
    movement.setPosition(0.5, 96, 0.5);
    movement.setLastPosition(movement.position());
    movement.setVerifiedLastPosition(movement.position(), "start of fall");
    movement.setOnGround(false);
    double gravityStep = -0.08 * 0.98F;
    movement.setBaseMotion(0, gravityStep, 0);
    assertGroundUnchanged(POSITION, new Position(0.5, 96 + gravityStep, 0.5), false);
    assertClean();
  }

  void airborneGroundOnlyPacket() throws ReflectiveOperationException {
    try (var dispatcher = new MovementDispatcherTestSupport()) {
      startFall(dispatcher);
      var movement = client.meta().movement();
      for (int tick = 0; tick < 10; tick++) {
        var position = new Position(0.5, movement.positionY() + movement.baseMotionY(), 0.5);
        assertGroundUnchanged(POSITION, position, false);
      }
      assertTrue(movement.artificialFallDistance > 3);
      assertClean();
      var event = move(FLYING, movement.position(), true);
      var packet = assertInstanceOf(PlayerMovement.class, event.packet());
      assertDetected(event.isCancelled() || (event.dirty() && !packet.onGround()), "a ground-only packet during a fall");
    }
  }

  void suddenDrop(double distance) throws ReflectiveOperationException {
    try (var dispatcher = new MovementDispatcherTestSupport()) {
      startFall(dispatcher);
      var movement = client.meta().movement();
      var destination = new Position(0.5, movement.positionY() - distance, 0.5);
      var event = move(POSITION, destination, false);
      var packet = assertInstanceOf(PlayerMovement.class, event.packet());
      assertDetected(event.isCancelled() || (event.dirty() && !destination.equals(packet.position())),
        "an immediate " + distance + " block drop at the start of a fall");
    }
  }

  void flightWithoutPermission() {
    linker.linkSubscriptionsIn(new AbilityTracker());
    var abilities = client.meta().abilities();
    AbilityInPacket request = roundTrip(SERVERBOUND, ABILITIES_IN, VER_1_8, out ->
      out.writeByte(6).writeFloat(0.05F).writeFloat(0.1F));
    assertTrue(request.requestedFlying());
    assertFalse(abilities.allowFlying());
    receive(client, ABILITIES_IN, request);
    assertFalse(abilities.allowFlying());
    assertFalse(abilities.flying());
    assertFalse(abilities.acknowledgedFlying());

    abilities.setAllowFlying(true);
    assertFalse(receive(client, ABILITIES_IN, request).isCancelled());
    assertTrue(abilities.acknowledgedFlying());
    assertTrue(abilities.flying());
  }

  private void linkSteering() throws ReflectiveOperationException {
    linker.linkSubscription(new OneForAll<>(new MovementDispatcher()), MovementDispatcher.class.getMethod(
      "onInput", User.class, PlayerInputPacket.class));
  }

  private PlayerInputPacket steering(float forward, float strafe, boolean jumping, boolean dismounting) {
    return roundTrip(SERVERBOUND, PLAYER_INPUT, VER_1_8, out ->
      out.writeFloat(strafe).writeFloat(forward).writeByte((jumping ? 1 : 0) | (dismounting ? 2 : 0)));
  }

  void unmountedSteering(float forward, float strafe, boolean jumping, boolean dismounting) throws ReflectiveOperationException {
    linkSteering();
    PlayerInputPacket input = steering(forward, strafe, jumping, dismounting);
    assertEquals(jumping, input.jumping());
    assertEquals(dismounting, input.dismounting());

    var movement = client.meta().movement();
    movement.restoreRecordedVehicle(new Entity(91, null, false));
    assertFalse(receive(client, PLAYER_INPUT, input).isCancelled());
    assertTrue(movement.legacyVehicleKeyInput);
    assertClean();
    movement.restoreRecordedVehicle(null);
    movement.setPast(VEHICLE_DETACHMENT, 100);
    assertFalse(movement.isInVehicle());

    for (int tick = 0; tick < 4; tick++) {
      assertTrue(receive(client, PLAYER_INPUT, input).isCancelled());
      assertFalse(movement.legacyVehicleKeyInput);
      assertFalse(movement.clientPressedJump);
      assertEquals(tick + 1, reports);
      tick();
    }
  }

  void steeringAcrossMountChanges() throws ReflectiveOperationException {
    linkSteering();
    var movement = client.meta().movement();
    var input = steering(0.98F, 0, true, false);
    try (var feedback = new NativeFeedbackTestSupport()) {
      var boat = trackBoat(feedback);
      Packet mount = attachment(boat.entityId());
      assertTrue(PacketEventBus.dispatch(new PacketSendEvent(client, mount, true)).isEmpty());
      assertTrue(receive(client, PLAYER_INPUT, input).isCancelled());
      assertEquals(1, reports);
      var sent = PacketEventBus.dispatch(new PacketSendEvent(client, mount, false));
      assertFalse(receive(client, PLAYER_INPUT, input).isCancelled());
      assertFalse(movement.legacyVehicleKeyInput);
      acknowledge(sent.getLast());
      assertSame(boat, movement.vehicle());
      assertFalse(receive(client, PLAYER_INPUT, input).isCancelled());
      assertTrue(movement.legacyVehicleKeyInput);
      assertTrue(movement.clientPressedJump);
      var dismount = PacketEventBus.dispatch(new PacketSendEvent(client, attachment(-1), false));
      assertFalse(receive(client, PLAYER_INPUT, input).isCancelled());
      acknowledge(dismount.getLast());
      assertFalse(movement.isInVehicle());
      assertFalse(movement.legacyVehicleKeyInput);
      assertFalse(movement.clientPressedJump);
      assertEquals(1, reports);
      assertTrue(receive(client, PLAYER_INPUT, input).isCancelled());
      assertEquals(2, reports);
    }
  }

  void steeringDuringShortRide() throws ReflectiveOperationException {
    linkSteering();
    var movement = client.meta().movement();
    var input = steering(0.98F, 0, true, false);
    try (var feedback = new NativeFeedbackTestSupport()) {
      var boat = trackBoat(feedback);
      var mount = PacketEventBus.dispatch(new PacketSendEvent(client, attachment(boat.entityId())));
      var dismount = PacketEventBus.dispatch(new PacketSendEvent(client, attachment(-1)));
      assertFalse(receive(client, PLAYER_INPUT, input).isCancelled());
      assertFalse(movement.legacyVehicleKeyInput);
      acknowledge(mount.getLast());
      assertFalse(receive(client, PLAYER_INPUT, input).isCancelled());
      assertTrue(movement.legacyVehicleKeyInput);
      acknowledge(dismount.getLast());
      assertFalse(movement.legacyVehicleKeyInput);
      assertClean();
      assertTrue(receive(client, PLAYER_INPUT, input).isCancelled());
    }
  }

  void steeringAcrossRespawn() throws ReflectiveOperationException {
    var movement = client.meta().movement();
    var input = steering(0.98F, 0, true, false);
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new MovementDispatcher());
      var boat = trackBoat(feedback);
      var mount = PacketEventBus.dispatch(new PacketSendEvent(client, attachment(boat.entityId())));
      requestRespawn(client);
      assertTrue(sendRespawn(client, true).isEmpty());
      assertFalse(receive(client, PLAYER_INPUT, input).isCancelled());
      var respawn = sendRespawn(client, false);
      assertFalse(receive(client, PLAYER_INPUT, input).isCancelled());
      acknowledge(mount.getLast());
      assertFalse(receive(client, PLAYER_INPUT, input).isCancelled());
      assertTrue(movement.legacyVehicleKeyInput);
      acknowledge(respawn.getLast());
      assertFalse(movement.isInVehicle());
      assertNull(client.meta().connection().vehicleOf(client.entityId()));
      assertFalse(movement.legacyVehicleKeyInput);
      assertFalse(movement.clientPressedJump);
      assertClean();
      assertTrue(receive(client, PLAYER_INPUT, input).isCancelled());
      assertEquals(1, reports);
    }
  }

  private Entity trackBoat(NativeFeedbackTestSupport feedback) {
    feedback.linker.linkSubscriptionsIn(new EntityTracker());
    var boat = new Entity(91, new EntityTypeData("Boat", HitboxSize.of(1.375F, 0.5625F), 1, false, 0), false);
    client.meta().connection().enterEntity(boat);
    return boat;
  }

  private Packet attachment(int vehicleId) {
    return roundTrip(CLIENTBOUND, ATTACH_ENTITY, VER_1_8, out ->
      out.writeInt(client.entityId()).writeInt(vehicleId).writeByte(0));
  }

  private void acknowledge(Packet request) {
    var reply = NativeFeedbackTestSupport.acknowledgement(client, request);
    assertTrue(receive(client, TRANSACTION_IN, reply.packet()).isCancelled());
  }
}

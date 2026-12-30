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

import de.jpx3.intave.block.view.MockFullBlockStaticPlane;
import de.jpx3.intave.check.interaction.InteractionTestSupport;
import de.jpx3.intave.check.movement.update.SetOrAddMotion;
import de.jpx3.intave.module.dispatch.MovementDispatcherTestSupport;
import de.jpx3.intave.module.dispatch.TestTeleportController;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.immutable.PlayerMovement;
import de.jpx3.intave.packet.contract.mutable.MutableEntityVelocityPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerInputPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerMovement;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerTeleportPacket;
import de.jpx3.intave.packet.contract.mutable.MutableTeleportAcceptPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.Input;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.PositionAndRotation;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.user.User;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.world.PacketTerrain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.version.MinecraftVersions.VER26_4;
import static de.jpx3.intave.version.ProtocolVersions.VER_26_1_1;
import static de.jpx3.intave.version.ProtocolVersions.VER_26_4;
import static org.junit.jupiter.api.Assertions.*;

final class TeleportLandingTest extends ProtocolPacketTestBase {
  private static final Rotation VIEW = new Rotation(45, 0);
  private static final double GRAVITY_STEP = -0.08 * 0.98F;
  private MovementDispatcherTestSupport dispatcher;
  private User player;

  @BeforeEach
  void linkMovement() throws Exception {
    dispatcher = new MovementDispatcherTestSupport();
    MinecraftVersion.setCurrent(VER26_4);
    var teleports = new TestTeleportController(Runnable::run, sent -> {});
    linker.linkSubscriptionsIn(teleports);
    dispatcher.link(new InteractionTestSupport().interaction, teleports);
  }

  @AfterEach
  void closeDispatcher() throws Exception {
    dispatcher.close();
  }

  @Test
  void stationaryLandingAfterSplitTeleport() throws Exception {
    teleportDuringFall(VER_26_1_1, 64);
    stationaryLanding(null);
  }

  @Test
  void stationaryLandingAfterCombinedTeleport() throws Exception {
    teleportDuringFall(VER_26_4, 64);
    stationaryLanding(null);
  }

  @Test
  void landingWithRotationAfterTheSilentTick() throws Exception {
    teleportDuringFall(VER_26_1_1, 64);
    stationaryLanding(new Rotation(50, 0));
  }

  private void stationaryLanding(Rotation turn) {
    var movement = player.meta().movement();
    long tick = movement.currentTick();
    velocity(Motion.newEmpty());
    // Zero velocity produces no displacement or change of status. Gravity acts after travel.
    receive(player, CLIENT_TICK_END);
    assertEquals(tick + 1, movement.currentTick());
    assertEquals(VIEW, movement.rotation());
    assertEquals(GRAVITY_STEP, movement.baseMotionY(), 1E-10);
    assertFalse(movement.onGround);
    assertTrue(movement.artificialFallDistance > 0.5);
    assertLanding(turn);
  }

  @Test
  void airborneGroundClaimAfterTheSameResetStillReports() throws Exception {
    teleportDuringFall(VER_26_1_1, 72);
    velocity(Motion.newEmpty());
    receive(player, CLIENT_TICK_END);
    assertEquals(0, reports);
    var claim = move(FLYING, null, null, true);
    assertFalse(((PlayerMovement) claim.packet()).onGround());
    assertEquals(1, reports);
  }

  @Test
  void groundClaimBeforeGravityActsStillReports() throws Exception {
    teleportDuringFall(VER_26_1_1, 64);
    velocity(Motion.newEmpty());
    var claim = move(FLYING, null, null, true);
    assertFalse(((PlayerMovement) claim.packet()).onGround());
    assertEquals(1, reports);
  }

  @Test
  void turningOnTheResetTickAlreadyAdvancesGravity() throws Exception {
    teleportDuringFall(VER_26_1_1, 64);
    velocity(Motion.newEmpty());
    assertFalse(move(LOOK, null, new Rotation(50, 0), false).isCancelled());
    receive(player, CLIENT_TICK_END);
    assertLanding(null);
  }

  @Test
  void ordinaryLandingUsesTheFirstGravityStep() throws Exception {
    teleportDuringFall(VER_26_1_1, 64);
    assertLanding(null);
  }

  @Test
  void unconfirmedResetRemainsPending() throws Exception {
    teleportDuringFall(VER_26_1_1, 64);
    var movement = player.meta().movement();
    var reset = SetOrAddMotion.pendingOverride(Motion.newEmpty());
    reset.activate(movement);
    receive(player, CLIENT_TICK_END);
    assertTrue(reset.possible(movement));
    assertEquals(0, reports);
  }

  @Test
  void movingInputDoesNotJustifyAStationaryTick() throws Exception {
    teleportDuringFall(VER_26_1_1, 64);
    velocity(Motion.newEmpty());
    MutablePlayerInputPacket input = packet(player, PLAYER_INPUT);
    input.setInput(Input.none().withKeysSetTo(1, 0, false, false, false));
    receive(player, PLAYER_INPUT, input);
    receive(player, CLIENT_TICK_END);
    assertEquals(1, player.meta().movement().possibleTickAmbiguousUpdates().size());
  }

  @Test
  void resetAfterAGroundOnlyPacketWaitsForTheNextTick() throws Exception {
    teleportDuringFall(VER_26_1_1, 64);
    assertLanding(null);
    velocity(Motion.newEmpty());
    receive(player, CLIENT_TICK_END);
    assertEquals(1, player.meta().movement().possibleTickAmbiguousUpdates().size());
    assertTrue(player.meta().movement().onGround);
  }

  @Test
  void missingMovementCannotConsumeAnUpwardVelocity() throws Exception {
    teleportDuringFall(VER_26_1_1, 64);
    Motion impulse = velocity(new Motion(0, 0.5, 0));
    receive(player, CLIENT_TICK_END);
    var movement = player.meta().movement();
    assertEquals(1, movement.possibleTickAmbiguousUpdates().size());
    Position next = movement.position().add(impulse);
    assertFalse(move(POSITION, next, null, false).isCancelled());
    assertEquals(impulse.motionY(), movement.simulationResult().offsetMotion().motionY);
    assertEquals(0, reports);
  }

  private void assertLanding(Rotation turn) {
    var landing = move(turn == null ? FLYING : LOOK, null, turn, true);
    assertFalse(landing.isCancelled());
    assertEquals(0, reports);
    assertTrue(((PlayerMovement) landing.packet()).onGround());
    assertTrue(player.meta().movement().onGround);
    assertEquals(0, player.meta().movement().artificialFallDistance);
  }

  private void teleportDuringFall(int protocol, double height) throws Exception {
    player = user(protocol, MockFullBlockStaticPlane.createWithHorizontalPlaneAt(63));
    field(Binding.class, "protocolVersion").set(binding, protocol);
    field(Binding.class, "user").set(binding, player);
    PacketTerrain.pendingChunk(player, 0, 0).run();
    var movement = player.meta().movement();
    var start = new Position(0.5, 96, 0.5);
    movement.setPosition(start);
    movement.setLastPosition(start);
    movement.setVerifiedLastPosition(start, "fall");
    movement.setOnGround(false);
    movement.setBaseMotion(0, -0.75, 0);

    var destination = new Position(4.5, height, 4.5);
    MutablePlayerTeleportPacket teleport = WirePackets.createPlayPacket(Server.POSITION, protocol);
    teleport.setPosition(destination);
    teleport.setRotation(VIEW);
    teleport.setTeleportId(42);
    var sent = new PacketSendEvent(player, teleport);
    PacketEventBus.dispatch(sent);
    // The old fall continues locally until the teleport reaches the client.
    assertTrue(move(POSITION, new Position(0.5, 95.25, 0.5), null, false).isCancelled());
    receive(player, CLIENT_TICK_END);
    assertTrue(movement.artificialFallDistance > 0.5);

    acknowledge(sent.sendBefore().getFirst());
    MutableTeleportAcceptPacket accept = packet(player, TELEPORT_ACCEPT);
    accept.setTeleportId(42);
    if (player.meta().protocol().teleportAcceptIncludesPositionAndRotation()) {
      accept.setPositionAndRotation(new PositionAndRotation(destination, VIEW));
    }
    assertFalse(receive(player, TELEPORT_ACCEPT, accept).isCancelled());
    if (!player.meta().protocol().teleportAcceptIncludesPositionAndRotation()) {
      assertFalse(move(POSITION_LOOK, destination, VIEW, false).isCancelled());
    }
    acknowledge(sent.sendAfter().getFirst());
    assertTrue(movement.pendingTeleports.get().isEmpty());
    assertEquals(destination, movement.verifiedLastPosition());
    assertFalse(move(POSITION_LOOK, destination, VIEW, false).isCancelled());
    receive(player, CLIENT_TICK_END);
    assertEquals(GRAVITY_STEP, movement.baseMotionY(), 1E-10);
    assertEquals(0, reports);
  }

  private Motion velocity(Motion motion) {
    MutableEntityVelocityPacket packet = WirePackets.createPlayPacket(Server.ENTITY_VELOCITY, player.protocolVersion());
    packet.setEntityId(player.entityId());
    packet.setMotion(motion);
    var sent = new PacketSendEvent(player, packet);
    PacketEventBus.dispatch(sent);
    acknowledge(sent.sendBefore().getFirst());
    acknowledge(sent.sendAfter().getFirst());
    return packet.motionSnapshot();
  }

  private void acknowledge(Packet marker) {
    PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(player, marker));
  }

  private PacketReceiveEvent move(Client type, Position position, Rotation rotation, boolean ground) {
    Packet wire = packet(player, type);
    var packet = (MutablePlayerMovement) wire;
    if (position != null) {
      packet.setPosition(position);
    }
    if (rotation != null) {
      packet.setRotation(rotation);
    }
    packet.setOnGround(ground);
    return receive(player, type, wire);
  }
}

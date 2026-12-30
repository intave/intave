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

package de.jpx3.intave.check.movement.recording;

import de.jpx3.intave.block.view.PlaybackBlockView;
import de.jpx3.intave.check.interaction.InteractionTestSupport;
import de.jpx3.intave.module.dispatch.MovementDispatcherTestSupport;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.test.record.MovementRecording;
import de.jpx3.intave.module.test.record.action.ReceiveVelocity;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.world.PacketTerrain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_VELOCITY;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.*;

final class VerticalKnockbackPacketTest {
  private static final String RECORDING = "physics_test_runs/velocity/vertical_knockback_look_1.8.9.ptr";
  private static final int WIRE_VELOCITY_Y = 2891;
  private static final double EPSILON = 1E-10;
  private MovementDispatcherTestSupport dispatcher;
  private MovementRecording recording;
  private PlaybackBlockView blocks;
  private User user;

  @BeforeEach
  void setUp() throws Exception {
    dispatcher = new MovementDispatcherTestSupport();
    recording = MovementRecording.loadFrom(Resources.resourceFromJarOrTestBuild(RECORDING));
    blocks = new PlaybackBlockView(recording);
    var first = recording.frames().getFirst();
    blocks.updateBlocks(first.blocks());
    Position start = first.moveTo();
    user = MovementRecordingPhysicsTests.createReplayUser(recording, blocks, start);
    PacketTerrain.pendingChunk(user, start.getBlockX() >> 4, start.getBlockZ() >> 4).run();

    dispatcher.link(new InteractionTestSupport().interaction);
  }

  @AfterEach
  void tearDown() throws Exception {
    if (user != null) {
      UserRepository.unregisterUser(user.player());
    }
    if (dispatcher != null) {
      dispatcher.close();
    }
  }

  @Test
  void pitchChangesPreserveBothUnreportedTicksAtTheApex() {
    playKnockback(true);
  }

  @Test
  void fixedViewUsesGroundOnlyPacketsAtTheSameApex() {
    playKnockback(false);
  }

  @Test
  void reconstructedLookAppliesGravityToTheImplicitDisplacement() {
    var movement = user.meta().movement();
    // This impulse has only one unreported step, well clear of the floor.
    double hiddenY = playAscent(2726);
    Position apex = movement.verifiedLastPosition().add(0, hiddenY, 0);
    receive(null, Rotation.of(0, 5), false);
    assertEquals(apex.getY(), movement.verifiedLastPositionY(), EPSILON);
    double nextY = nextMotionY(hiddenY);
    assertEquals(nextY, movement.baseMotionY(), EPSILON);
    receive(apex.add(0, nextY, 0), Rotation.of(0, 6), false);
    assertEquals(nextY, movement.simulationResult().offsetMotion().motionY, EPSILON);
    assertEquals(0, user.meta().violationLevel().physicsVL, EPSILON);
  }

  @Test
  void impossibleRiseAfterTwoLookPacketsStillAccumulatesViolations() {
    playAscent(WIRE_VELOCITY_Y);
    receive(null, Rotation.of(0, 5), false);
    receive(null, Rotation.of(0, 6), false);
    var violations = user.meta().violationLevel();
    assertEquals(0, violations.physicsVL, EPSILON);
    receive(user.meta().movement().verifiedLastPosition().add(0, 0.15, 0), Rotation.of(0, 7), false);
    assertTrue(violations.physicsOffset > 0);
    assertTrue(violations.physicsVL > 0);
  }

  private double playAscent(int wireMotionY) {
    Position position = user.meta().movement().position();
    sendVelocity(wireMotionY);
    double motionY = wireMotionY / 8000.0;
    for (int tick = 1; tick <= 4; tick++) {
      position = position.add(0, motionY, 0);
      receive(position, Rotation.of(0, tick), false);
      motionY = nextMotionY(motionY);
    }
    return motionY;
  }

  private static double nextMotionY(double motionY) {
    return (motionY - 0.08) * 0.98F;
  }

  private void playKnockback(boolean rotate) {
    var movement = user.meta().movement();
    Rotation initialRotation = recording.frames().getFirst().rotateTo();
    movement.setRotation(initialRotation);
    // The client moves four times before omitting two positions at the apex.
    double apexY = WIRE_VELOCITY_Y / 8000.0;
    for (int step = 0; step < 4; step++) apexY = nextMotionY(apexY);
    double descentY = nextMotionY(apexY);
    double reportedStepY = nextMotionY(descentY);
    int impulses = 0;
    int sinceVelocity = -1;
    for (int tick = 1; tick < recording.frameCount(); tick++) {
      var frame = recording.frames().get(tick);
      blocks.updateBlocks(frame.blocks());
      for (var action : recording.actions()) {
        if (action instanceof ReceiveVelocity velocity && velocity.tickRange().start() == tick) {
          assertEquals(WIRE_VELOCITY_Y / 8000.0, velocity.motion().motionY);
          sendVelocity(WIRE_VELOCITY_Y);
          impulses++;
          sinceVelocity = 0;
        }
      }

      String context = "tick " + tick;
      long before = movement.currentTick();
      double previousY = movement.verifiedLastPositionY();
      receive(frame.moveTo(), rotate ? frame.rotateTo() : null, frame.clientOnGround());
      assertEquals(initialRotation.yaw(), movement.rotationYaw(), context);
      if (!rotate) assertEquals(initialRotation.pitch(), movement.rotationPitch(), context);
      if (sinceVelocity == 4 || sinceVelocity == 5) {
        assertNull(frame.moveTo(), context);
        assertNotNull(frame.rotateTo(), context);
        assertEquals(before + 1, movement.currentTick(), context);
        assertEquals(previousY, movement.verifiedLastPositionY(), EPSILON, context);
        assertEquals(apexY, movement.baseMotionY(), EPSILON, context);
        assertFalse(movement.postTickMotionCandidates().isEmpty(), context);
        for (var candidate : movement.postTickMotionCandidates()) {
          assertEquals(movement.baseMotionY(), candidate.motion().motionY, EPSILON, context);
        }
      } else if (sinceVelocity == 6 || sinceVelocity == 7) {
        assertNotNull(frame.moveTo(), context);
        // The first position spans three client ticks. Only the last step feeds drag.
        if (sinceVelocity == 6) {
          assertEquals(apexY + descentY + reportedStepY, frame.moveTo().getY() - previousY, EPSILON, context);
        }
        double expectedY = sinceVelocity == 6 ? reportedStepY : nextMotionY(reportedStepY);
        assertEquals(expectedY, movement.simulationResult().offsetMotion().motionY, EPSILON, context);
        assertEquals(expectedY, movement.offsetMotionY(), EPSILON, context);
      }
      assertEquals(0, user.meta().violationLevel().physicsOffset, EPSILON, context);
      assertEquals(0, user.meta().violationLevel().physicsVL, EPSILON, context);
      if (sinceVelocity >= 0) sinceVelocity++;
    }
    assertEquals(12, impulses);
  }

  private void sendVelocity(int y) {
    Packet velocity = roundTrip(CLIENTBOUND, ENTITY_VELOCITY, user.protocolVersion(), buffer -> {
      VARINT.encode(buffer, user.entityId());
      buffer.writeShort(0).writeShort(y).writeShort(0);
    });
    var packets = PacketEventBus.dispatch(new PacketSendEvent(user, velocity));
    assertEquals(3, packets.size());
    PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, packets.getFirst()));
    PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, packets.getLast()));
  }

  private void receive(Position position, Rotation rotation, boolean onGround) {
    Client type = position == null
      ? (rotation == null ? Client.FLYING : Client.LOOK)
      : (rotation == null ? Client.POSITION : Client.POSITION_LOOK);
    Packet packet = roundTrip(SERVERBOUND, type, user.protocolVersion(), buffer -> {
      if (position != null) Position.STREAM_CODEC.encode(buffer, position);
      if (rotation != null) Rotation.STREAM_CODEC.encode(buffer, rotation);
      buffer.writeBoolean(onGround);
    });
    var event = new PacketReceiveEvent(user, packet);
    PacketEventBus.dispatch(event);
    assertFalse(event.isCancelled());
    var movement = user.meta().movement();
    if (position != null) assertEquals(position, movement.verifiedLastPosition());
    if (rotation != null) assertEquals(rotation.pitch(), movement.rotationPitch());
  }
}

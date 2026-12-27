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

import de.jpx3.intave.module.dispatch.MovementDispatcher;
import de.jpx3.intave.module.feedback.FeedbackRequest;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.feedback.analysis.FeedbackResult;
import de.jpx3.intave.module.linker.OneForAll;
import de.jpx3.intave.module.tracker.player.ConnectionTracker;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Client;
import de.jpx3.intave.packet.contract.mutable.MutableEntityVelocityPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;
import io.netty.buffer.ByteBuf;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.function.ThrowingConsumer;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.*;
import static de.jpx3.intave.module.feedback.NativeFeedbackTestSupport.queueAcknowledgement;
import static de.jpx3.intave.module.feedback.analysis.FeedbackStatus.*;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.*;
import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_VELOCITY;
import static de.jpx3.intave.packet.contract.PacketType.Server.KEEP_ALIVE_OUT;
import static de.jpx3.intave.packet.contract.PacketType.Server.RESOURCE_PACK_PUSH;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.share.PlayerDigAction.START_DESTROY_BLOCK;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;
import static org.junit.jupiter.api.Assertions.*;

final class LegacyFeedbackScenarios extends LegacyPacketScenarios {
  static DynamicTest feedback(String setting, ThrowingConsumer<LegacyFeedbackScenarios> test) {
    return scenario(setting, LegacyFeedbackScenarios::new, test);
  }

  void unansweredKeepAlives() throws ReflectiveOperationException {
    try (var feedback = new NativeFeedbackTestSupport()) {
      linker.linkSubscriptionsIn(new ConnectionTracker());
      var connection = client.meta().connection();
      var confirmed = new ArrayList<Integer>();
      for (int id : List.of(81, -82)) {
        Packet challenge = roundTrip(CLIENTBOUND, KEEP_ALIVE_OUT, VER_1_8, out -> VARINT.encode(out, id));
        PacketEventBus.dispatch(new PacketSendEvent(client, challenge));
        confirm(queueAcknowledgement(client, () -> confirmed.add(id)));
        tick();
      }
      // Protocol 47 tracks these separately. A transaction cannot supply a missing ping sample.
      assertEquals(List.of(81, -82), confirmed);
      assertEquals(0, connection.feedback().pendingCount());
      assertEquals(Set.of(81L, -82L), connection.pendingKeepAliveIdentifiers());
      assertTrue(connection.latencyDifferenceBalance().isEmpty());
    }
  }

  void delayedKnockback(int ticks) throws ReflectiveOperationException {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscription(new OneForAll<>(new MovementDispatcher()), MovementDispatcher.class.getMethod(
        "sentVelocityPacket", User.class, MutableEntityVelocityPacket.class, PacketSendEvent.class, Cancellable.class));
      Packet velocity = roundTrip(CLIENTBOUND, ENTITY_VELOCITY, VER_1_8, out -> {
        VARINT.encode(out, client.entityId());
        out.writeShort(1600).writeShort(3200).writeShort(0);
      });
      var sent = PacketEventBus.dispatch(new PacketSendEvent(client, velocity));
      assertEquals(3, sent.size());
      assertSame(velocity, sent.get(1));
      var movement = client.meta().movement();
      var update = movement.pendingVelocityUpdates.getFirst();
      assertFalse(update.possible(movement));
      confirm(NativeFeedbackTestSupport.acknowledgement(client, sent.getFirst()));
      assertTrue(update.possible(movement));
      // The client may have processed only the transaction preceding the velocity.
      for (int tick = 0; tick < ticks; tick++) {
        assertTrue(update.canBePostponed(movement));
        tick();
        movement.tickComplete(false, false, true);
      }
      assertEquals(1, movement.pendingVelocityPackets.get());
      assertClean();
      confirm(NativeFeedbackTestSupport.acknowledgement(client, sent.getLast()));
      assertFalse(update.canBePostponed(movement), "knockback is due on the confirming tick");
      assertEquals(0, movement.pendingVelocityPackets.get());
      var motion = movement.applyPendingVelocity(Motion.newEmpty());
      assertEquals(0.2, motion.motionX(), 1E-6);
      assertEquals(0.4, motion.motionY(), 1E-6);
      assertTrue(movement.applyPendingVelocity(Motion.newEmpty()).isZero(), "apply the impulse only once");
    }
  }

  void skippedConfirmation() throws ReflectiveOperationException {
    var stream = client.meta().connection().feedback();
    var replies = new ArrayList<FeedbackResult>();
    var callbacks = new ArrayList<Integer>();
    try (var feedback = new NativeFeedbackTestSupport();
         var subscription = stream.observe().includeEmulated().subscribe(replies::add)) {
      var first = queueAcknowledgement(client, () -> callbacks.add(1));
      queueAcknowledgement(client, () -> callbacks.add(2));
      var third = queueAcknowledgement(client, () -> callbacks.add(3));
      confirm(first);
      assertEquals(List.of(1), callbacks);
      assertEquals(ACKNOWLEDGED, replies.get(0).status());
      assertClean();
      confirm(third);
      assertEquals(List.of(1, 2, 3), callbacks, "withholding a reply must not stall server updates");
      assertEquals(3, replies.size());
      assertEquals(EMULATED, replies.get(1).status());
      assertFalse(replies.get(1).measured(), "a skipped reply is not a real latency sample");
      assertEquals(ACKNOWLEDGED, replies.get(2).status());
      assertEquals(0, stream.pendingCount());
    }
  }

  void stalledConfirmation() throws ReflectiveOperationException {
    try (var feedback = new NativeFeedbackTestSupport()) {
      var reply = queueAcknowledgement(client, () -> {});
      var pending = client.meta().connection().feedbackQueue().peek();
      assertNotNull(pending);
      var target = new BlockPosition(0, 63, 0);
      assertFalse(attack().isCancelled());
      assertFalse(dig(START_DESTROY_BLOCK, target, Direction.UP).isCancelled());
      assertFalse(use("stone", target, Direction.UP, RawVector3d.ZERO).isCancelled());
      assertClean();
      // Age just this request without sleeping or changing the machine clock.
      field(FeedbackRequest.class, "created").setLong(pending, System.nanoTime() - TimeUnit.SECONDS.toNanos(20));
      assertTrue(attack().isCancelled(), "attack during feedback outage");
      assertTrue(dig(START_DESTROY_BLOCK, target, Direction.UP).isCancelled(), "mining during feedback outage");
      assertTrue(use("stone", target, Direction.UP, RawVector3d.ZERO).isCancelled(), "placement during feedback outage");
      confirm(reply);
      assertFalse(attack().isCancelled(), "normal play resumes after acknowledgement");
      assertFalse(dig(START_DESTROY_BLOCK, target, Direction.UP).isCancelled());
      assertFalse(use("stone", target, Direction.UP, RawVector3d.ZERO).isCancelled());
    }
  }

  private void confirm(PacketReceiveEvent reply) {
    assertTrue(receive(client, TRANSACTION_IN, reply.packet()).isCancelled());
  }

  void spectateOutsideSpectator() {
    var abilities = client.meta().abilities();
    abilities.setGameMode(GameMode.SPECTATOR);
    assertTrue(forwarded(SPECTATE, bytes -> UUID.encode(bytes, new java.util.UUID(0, 1))));
    assertClean();
    abilities.setGameMode(GameMode.SURVIVAL);
    assertFalse(abilities.maySendSpectatorAction());
    boolean accepted = forwarded(SPECTATE, bytes -> UUID.encode(bytes, client.player().getUniqueId()));
    tick();
    assertDetected(!accepted, "spectating in survival");
  }

  void offeredPackStatus() {
    int id = PacketTypeRegistries.clientbound().idOf(PLAY, RESOURCE_PACK_PUSH, VER_1_8);
    assertTrue(id >= 0);
    var offer = channel.alloc().buffer();
    VARINT.encode(offer, id);
    VARINT_STRING.encode(offer, "https://example.invalid/resources.zip");
    VARINT_STRING.encode(offer, "");
    assertTrue(channel.writeOutbound(offer));
    channel.<ByteBuf>readOutbound().release();
    assertTrue(acceptPack(), "normal acknowledgement after a pack offer");
    tick();
    assertClean();
  }

  void unsolicitedPackStatus() {
    tick();
    assertClean();
    boolean accepted = acceptPack();
    tick();
    assertDetected(!accepted, "resource pack acknowledgement without a server offer");
  }

  private boolean acceptPack() {
    return forwarded(RESOURCE_PACK_STATUS, bytes -> {
      VARINT_STRING.encode(bytes, "");
      VARINT.encode(bytes, 3); // ACCEPTED
    });
  }

  // Include wire registration and cancellation in these assertions.
  private boolean forwarded(Client type, Consumer<ByteBuf> payload) {
    int id = PacketTypeRegistries.serverbound().idOf(PLAY, type, VER_1_8);
    assertTrue(id >= 0, type.name());
    var bytes = channel.alloc().buffer();
    VARINT.encode(bytes, id);
    payload.accept(bytes);
    if (!channel.writeInbound(bytes)) {
      return false;
    }
    channel.<ByteBuf>readInbound().release();
    return true;
  }
}

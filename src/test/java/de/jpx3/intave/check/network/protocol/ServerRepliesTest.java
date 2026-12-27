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

import de.jpx3.intave.check.network.Protocol;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.tracker.player.AbilityTracker;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.immutable.SpectatePacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.connection.ResourcePackStatusWirePacket;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.user.User;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Client.RESOURCE_PACK_STATUS;
import static de.jpx3.intave.packet.contract.PacketType.Client.SPECTATE;
import static de.jpx3.intave.packet.contract.PacketType.Client.TRANSACTION_IN;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.packet.contract.immutable.ResourcePackStatusPacket.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.registry;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;
import static org.junit.jupiter.api.Assertions.*;

final class ServerRepliesTest extends ProtocolPacketTestBase {
  private User monitoredUser(int protocol) {
    var user = user(protocol);
    linker.linkSubscriptionsIn(new Constraints(user, check));
    return user;
  }

  @Test
  void rejectedPacketsAddZeroPointsToProtocol() {
    var user = user(VER_1_8);
    var constraints = new Constraints(user, check);
    for (var type : List.of(SPECTATE, RESOURCE_PACK_STATUS)) {
      var violation = constraints.buildRejectedPacketViolation(user, packet(user, type), "unexpected request");
      assertSame(Protocol.class, violation.checkClass());
      assertEquals(user.id(), violation.playerId());
      assertEquals(0, violation.addedViolationPoints());
      assertEquals(type.lookupName(), violation.granular().get("unexpected"));
      assertEquals("unexpected request", violation.granular().get("reason"));
    }
  }

  @Test
  void rejectedPacketsReportOnceEachAndLeaveTransactionFeedbackPending() throws ReflectiveOperationException {
    var user = monitoredUser(VER_1_8);
    user.meta().abilities().setGameMode(GameMode.SURVIVAL);
    try (var feedback = new NativeFeedbackTestSupport()) {
      var stream = user.meta().connection().feedback();
      var reply = NativeFeedbackTestSupport.queueAcknowledgement(user, () -> {});
      assertSame(TRANSACTION_IN, reply.packet().type());
      assertEquals(1, stream.pendingCount());

      assertTrue(receive(user, SPECTATE).isCancelled());
      assertEquals(1, reports);
      assertFalse(replyAllowed(user, "", ACCEPTED));
      assertEquals(2, reports);
      assertEquals(1, stream.pendingCount());

      assertTrue(receive(user, TRANSACTION_IN, reply.packet()).isCancelled());
      assertEquals(0, stream.pendingCount());
      assertEquals(2, reports);
    }
  }

  @Test
  void respawnKeepsAcceptedOffersButNeverCreatesAnotherOne() {
    var user = monitoredUser(VER_1_8);
    offer(user, "pack");
    assertTrue(replyAllowed(user, "pack", ACCEPTED));
    requestRespawn(user);
    sendRespawn(user, true);
    sendRespawn(user, false);
    assertTrue(replyAllowed(user, "pack", SUCCESSFULLY_LOADED));
    assertFalse(replyAllowed(user, "pack", SUCCESSFULLY_LOADED));
    assertFalse(replyAllowed(user, "", ACCEPTED));
  }

  @Test
  void spectatorPermissionEndsWhenTheSurvivalRespawnIsAcknowledged() throws ReflectiveOperationException {
    var user = monitoredUser(VER_1_8);
    user.meta().abilities().setGameMode(GameMode.SPECTATOR);
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new AbilityTracker());
      assertTrue(sendRespawn(user, true).isEmpty());
      assertFalse(receive(user, SPECTATE).isCancelled());
      var sent = sendRespawn(user, false);
      assertFalse(receive(user, SPECTATE).isCancelled());
      assertEquals(0, reports);
      var reply = NativeFeedbackTestSupport.acknowledgement(user, sent.getLast());
      assertTrue(receive(user, TRANSACTION_IN, reply.packet()).isCancelled());
      assertTrue(receive(user, SPECTATE).isCancelled());
      assertEquals(1, reports);
    }
  }

  @Test
  void spectatorTeleportFollowsConfirmedAndPendingGameModes() {
    var user = monitoredUser(VER_1_8);
    var abilities = user.meta().abilities();
    abilities.setGameMode(GameMode.NOT_SET);
    assertFalse(receive(user, SPECTATE).isCancelled());
    abilities.setGameMode(GameMode.CREATIVE);
    assertTrue(receive(user, SPECTATE).isCancelled());

    var enter = abilities.recordGameMode(GameMode.SPECTATOR);
    assertFalse(receive(user, SPECTATE).isCancelled());
    enter.run();
    var leave = abilities.recordGameMode(GameMode.SURVIVAL);
    assertFalse(receive(user, SPECTATE).isCancelled());
    assertEquals(1, reports);
    leave.run();
    assertTrue(receive(user, SPECTATE).isCancelled());
    assertEquals(2, reports);
  }

  @Test
  void spectatorTeleportPreservesTheTargetOnEveryRegisteredProtocol() {
    UUID target = UUID.randomUUID();
    for (int protocol : registry(SERVERBOUND).supportedProtocolVersions()) {
      if (registry(SERVERBOUND).idOf(PLAY, SPECTATE, protocol) < 0) {
        continue;
      }
      SpectatePacket teleport = roundTrip(SERVERBOUND, SPECTATE, protocol, bytes -> {
        bytes.writeLong(target.getMostSignificantBits());
        bytes.writeLong(target.getLeastSignificantBits());
      });
      assertEquals(target, teleport.targetId());
    }
  }

  @Test
  void acceptanceAndCompletionEachRequireAnOutstandingOffer() {
    var user = monitoredUser(VER_1_8);
    offer(user, "pack");
    assertFalse(replyAllowed(user, "other", ACCEPTED));
    assertFalse(replyAllowed(user, "pack", INVALID_URL));
    assertTrue(replyAllowed(user, "pack", ACCEPTED));
    assertFalse(replyAllowed(user, "pack", ACCEPTED));
    assertFalse(replyAllowed(user, "pack", DECLINED));
    assertTrue(replyAllowed(user, "pack", SUCCESSFULLY_LOADED));
    assertFalse(replyAllowed(user, "pack", SUCCESSFULLY_LOADED));
  }

  @Test
  void overlappingOffersCanFinishOutOfOrderAndShareAnEmptyHash() {
    var user = monitoredUser(VER_1_8);
    offer(user, "");
    offer(user, "other");
    offer(user, "");
    assertTrue(replyAllowed(user, "", ACCEPTED));
    assertTrue(replyAllowed(user, "", DECLINED));
    assertFalse(replyAllowed(user, "", ACCEPTED));
    assertTrue(replyAllowed(user, "other", FAILED_DOWNLOAD));
    assertFalse(replyAllowed(user, "other", ACCEPTED));
    assertTrue(replyAllowed(user, "", FAILED_DOWNLOAD));
    assertFalse(replyAllowed(user, "", FAILED_DOWNLOAD));
  }

  @Test
  void onlyForwardedOffersSurviveUntilCompletionOrANewLogin() {
    var user = monitoredUser(VER_1_8);
    PacketEventBus.dispatch(new PacketSendEvent(user, pack("cancelled"), true));
    assertFalse(replyAllowed(user, "cancelled", ACCEPTED));
    offer(user, "pack");
    PacketEventBus.dispatch(new PacketSendEvent(user, WirePackets.createPlayPacket(RESPAWN, VER_1_8)));
    assertTrue(replyAllowed(user, "pack", ACCEPTED));
    PacketEventBus.dispatch(new PacketSendEvent(user, WirePackets.createPlayPacket(LOGIN, VER_1_8)));
    assertFalse(replyAllowed(user, "pack", SUCCESSFULLY_LOADED));
  }

  @Test
  void modernUuidFeedbackIsIndependentOfLegacyOffers() {
    var user = monitoredUser(765);
    var status = ResourcePackStatusWirePacket.of(UUID.randomUUID(), INVALID_URL);
    assertFalse(receive(user, RESOURCE_PACK_STATUS, status).isCancelled());
    assertEquals(0, reports);
  }

  private void offer(User user, String hash) {
    PacketEventBus.dispatch(new PacketSendEvent(user, pack(hash)));
  }

  private Packet pack(String hash) {
    return roundTrip(CLIENTBOUND, RESOURCE_PACK_PUSH, VER_1_8, bytes -> {
      VARINT_STRING.encode(bytes, "https://example.invalid/resources.zip");
      VARINT_STRING.encode(bytes, hash);
    });
  }

  private boolean replyAllowed(User user, String hash, int action) {
    Packet status = roundTrip(SERVERBOUND, RESOURCE_PACK_STATUS, VER_1_8, bytes -> {
      VARINT_STRING.encode(bytes, hash);
      VARINT.encode(bytes, action);
    });
    int before = reports;
    boolean cancelled = receive(user, RESOURCE_PACK_STATUS, status).isCancelled();
    assertEquals(before + (cancelled ? 1 : 0), reports, "only rejected replies should report");
    return !cancelled;
  }
}

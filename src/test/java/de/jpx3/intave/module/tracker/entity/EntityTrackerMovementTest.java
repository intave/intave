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
import de.jpx3.intave.entity.size.HitboxSize;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.nayoro.Nayoro;
import de.jpx3.intave.packet.contract.PacketContract;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.TypedPacketContract;
import de.jpx3.intave.packet.contract.mutable.MutableEntityPositionPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.*;

final class EntityTrackerMovementTest {
  private static final int ID = 123;
  private final List<Player> players = new ArrayList<>();
  private NativeFeedbackTestSupport feedback;
  private EntityTracker tracker;

  @BeforeEach
  void linkTracker() throws Exception {
    feedback = new NativeFeedbackTestSupport();
    feedback.register(new Nayoro());
    tracker = new EntityTracker();
    feedback.linker.linkSubscriptionsIn(tracker);
    MinecraftVersion.setCurrent(new MinecraftVersion(1, 8, 8));
  }

  @AfterEach
  void unlinkTracker() throws Exception {
    players.forEach(UserRepository::unregisterUser);
    feedback.close();
  }

  @Test
  void spawnMoveTeleportAndMoveAdvanceOnlyOnTheirOwnAcknowledgements() {
    for (int protocol : new int[]{47, 776}) {
      User user = client(protocol);
      Entity entity = spawn(user);
      entity.setResponseTracingEnabled(true);
      entity.clientSynchronized = false;
      int scale = protocol == 47 ? 32 : 4096;
      assertEquals(-12.5, entity.immediateServerPosition.getX());

      var first = send(user, REL_ENTITY_MOVE, move(protocol, REL_ENTITY_MOVE, ID, scale / 2), false);
      assertEquals(-12, entity.immediateServerPosition.getX());
      Server absoluteType = protocol == 47 ? ENTITY_TELEPORT : ENTITY_POSITION_SYNC;
      var teleport = absolute(protocol, absoluteType, -4.25);
      var second = send(user, absoluteType, teleport, false);
      assertEquals(-4.25, entity.immediateServerPosition.getX());
      teleport.setPosition(new Position(99, 99, 99));
      var third = send(user, REL_ENTITY_MOVE_LOOK, move(protocol, REL_ENTITY_MOVE_LOOK, ID, -1), false);
      double end = -4.25 - 1.0 / scale;
      assertEquals(end, entity.immediateServerPosition.getX());
      assertEquals(64, entity.immediateServerPosition.getY());
      assertEquals(-12.5 * scale, entity.serverPosX);
      assertEquals(0, entity.position.newPosRotationIncrements);
      assertEquals(3, entity.pendingFeedbackPackets());

      acknowledge(user, first, REL_ENTITY_MOVE);
      assertEquals(-12, entity.position.newPosX);
      assertFalse(entity.clientSynchronized);
      acknowledge(user, second, absoluteType);
      assertEquals(-4.25, entity.position.newPosX);
      assertTrue(entity.clientSynchronized);
      acknowledge(user, third, REL_ENTITY_MOVE_LOOK);
      assertEquals(end, entity.position.newPosX);
      assertEquals(0, entity.pendingFeedbackPackets());
    }
  }

  @Test
  void deathStatusWaitsForItsOwnAcknowledgementAndOnlyUpdatesTheOriginalEntity() {
    for (int protocol : new int[]{47, 776}) {
      User user = client(protocol);
      Entity original = spawn(user);
      original.health = 18f;
      original.setResponseTracingEnabled(true);
      var movement = send(user, REL_ENTITY_MOVE, move(protocol, REL_ENTITY_MOVE, ID, 1), false);
      var status = roundTrip(CLIENTBOUND, ENTITY_STATUS, protocol, out -> out.writeInt(ID).writeByte(3));
      var death = send(user, ENTITY_STATUS, status, false);
      assertEquals(2, original.pendingFeedbackPackets());
      assertEquals(18f, original.health);
      assertFalse(original.fakeDead);

      acknowledge(user, movement, REL_ENTITY_MOVE);
      assertEquals(1, original.pendingFeedbackPackets());
      assertEquals(18f, original.health);
      assertFalse(original.fakeDead);

      Entity replacement = spawn(user);
      replacement.health = 20f;
      acknowledge(user, death, ENTITY_STATUS);
      assertEquals(0, original.pendingFeedbackPackets());
      assertEquals(0f, original.health);
      assertTrue(original.fakeDead);
      assertEquals(20f, replacement.health);
      assertFalse(replacement.fakeDead);
    }
  }

  @Test
  void syncReseedsBothBasesAndRelativeTeleportUsesTheLastSentTarget() {
    User user = client(776);
    Entity entity = spawn(user);
    entity.setResponseTracingEnabled(true);
    double x = -5.0001;
    var sync = absolute(776, ENTITY_POSITION_SYNC, x);
    var first = send(user, ENTITY_POSITION_SYNC, sync, false);
    var second = send(user, REL_ENTITY_MOVE, move(776, REL_ENTITY_MOVE, ID, 1), false);
    double moved = (Math.round(x * 4096) + 1) / 4096.0;
    assertEquals(moved, entity.immediateServerPosition.getX());
    var relativeTeleport = roundTrip(CLIENTBOUND, ENTITY_TELEPORT, 776, out -> {
      VARINT.encode(out, ID);
      out.writeDouble(2).writeDouble(65).writeDouble(-3);
      out.writeZero(24 + 8);
      out.writeInt(1).writeBoolean(false); // Relative X only
    });
    var third = send(user, ENTITY_TELEPORT, relativeTeleport, false);
    assertEquals(moved + 2, entity.immediateServerPosition.getX());
    assertEquals(65, entity.immediateServerPosition.getY());
    assertEquals(-12.5, entity.position.posX);
    acknowledge(user, first, ENTITY_POSITION_SYNC);
    assertEquals(x, entity.position.newPosX);
    acknowledge(user, second, REL_ENTITY_MOVE);
    assertEquals(moved, entity.position.newPosX);
    acknowledge(user, third, ENTITY_TELEPORT);
    assertEquals(moved + 2, entity.position.newPosX);
    assertEquals(-3, entity.position.newPosZ);

    // Modern teleports move the interpolation target. Relative moves still use the last codec base.
    var nextMove = send(user, REL_ENTITY_MOVE, move(776, REL_ENTITY_MOVE, ID, 2), false);
    double nextX = moved + 2.0 / 4096;
    assertEquals(nextX, entity.immediateServerPosition.getX());
    acknowledge(user, nextMove, REL_ENTITY_MOVE);
    assertEquals(nextX, entity.position.newPosX);
  }

  @Test
  void steppedMovementDecodesEachStepAndConfirmsTheEndpointOnce() {
    User user = client(777);
    Entity entity = spawn(user);
    var sync = absolute(777, ENTITY_POSITION_SYNC, 1.0001);
    send(user, ENTITY_POSITION_SYNC, sync, false);
    entity.setResponseTracingEnabled(true);
    var movement = roundTrip(CLIENTBOUND, REL_ENTITY_MOVE, 777, out -> {
      VARINT.encode(out, ID);
      VARINT.encode(out, 4); // Two steps
      VARINT.encode(out, 0);
      out.writeShort(1).writeZero(4);
      VARINT.encode(out, 3);
      out.writeShort(-1).writeZero(4);
    });
    var sent = send(user, REL_ENTITY_MOVE, movement, false);
    assertEquals(1.0, entity.immediateServerPosition.getX());
    assertEquals(1.0001, entity.position.newPosX);
    acknowledge(user, sent, REL_ENTITY_MOVE);
    assertEquals(1.0, entity.position.newPosX);
  }

  @Test
  void lateAckCannotRewindAnEntityAfterTracingStops() {
    User user = client(47);
    Entity entity = spawn(user);
    entity.setResponseTracingEnabled(true);
    var pending = send(user, ENTITY_TELEPORT, absolute(47, ENTITY_TELEPORT, -5), false);
    entity.setResponseTracingEnabled(false);
    var moved = send(user, REL_ENTITY_MOVE, move(47, REL_ENTITY_MOVE, ID, 32), false);
    assertEquals(1, moved.size());
    acknowledge(user, pending, ENTITY_TELEPORT);
    assertEquals(-4, entity.position.newPosX);
    assertFalse(entity.clientSynchronized);
    assertEquals(0, entity.pendingFeedbackPackets());
  }

  @Test
  void lookOnlyPacketsKeepTheirFeedbackAcrossTheFieldOrderChange() {
    for (int protocol : new int[]{47, 776, 777}) {
      User user = client(protocol);
      Entity entity = spawn(user);
      entity.setResponseTracingEnabled(true);
      var look = roundTrip(CLIENTBOUND, ENTITY_LOOK, protocol, out -> {
        VARINT.encode(out, ID);
        if (protocol >= 777) out.writeBoolean(true);
        out.writeByte(-37).writeByte(64);
        if (protocol < 777) out.writeBoolean(true);
      });
      var packets = send(user, ENTITY_LOOK, look, false);
      assertEquals(0, entity.position.newPosRotationIncrements);
      acknowledge(user, packets, ENTITY_LOOK);
      assertEquals(-12.5, entity.position.newPosX);
      assertEquals(3, entity.position.newPosRotationIncrements);
    }
  }

  @Test
  void cancelledAndUnknownMovesAreIgnoredAndUntracedMovesApplyImmediately() {
    User user = client(776);
    Entity entity = spawn(user);
    entity.setResponseTracingEnabled(true);
    assertTrue(send(user, ENTITY_TELEPORT, absolute(776, ENTITY_TELEPORT, 80), true).isEmpty());
    var movement = move(776, REL_ENTITY_MOVE, ID, 4096);
    assertTrue(send(user, REL_ENTITY_MOVE, movement, true).isEmpty());
    assertEquals(1, send(user, REL_ENTITY_MOVE, move(776, REL_ENTITY_MOVE, ID + 1, 4096), false).size());
    assertEquals(-12.5, entity.immediateServerPosition.getX());
    assertEquals(0, entity.pendingFeedbackPackets());
    entity.setResponseTracingEnabled(false);
    assertEquals(1, send(user, REL_ENTITY_MOVE, movement, false).size());
    assertEquals(-11.5, entity.position.newPosX);
    assertEquals(-11.5, entity.immediateServerPosition.getX());
    assertFalse(entity.clientSynchronized);
  }

  private User client(int protocol) {
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    UUID uuid = UUID.randomUUID();
    Player player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      case "getUniqueId" -> uuid;
      default -> null;
    });
    User user = UserFactory.createTestUserFor(player, protocol);
    UserRepository.manuallyRegisterUser(player, user);
    players.add(player);
    return user;
  }

  private Entity spawn(User user) {
    var type = new EntityTypeData("Player", HitboxSize.playerDefault(), 105, true, 1);
    return tracker.processEntitySpawn(user, ID, type, new Position(-12.5, 64, 3), true);
  }

  private PacketContract move(int protocol, Server type, int id, int dx) {
    return roundTrip(CLIENTBOUND, type, protocol, out -> {
      VARINT.encode(out, id);
      if (protocol == 47) out.writeByte(dx).writeZero(2);
      else out.writeShort(dx).writeZero(4);
      if (type == REL_ENTITY_MOVE_LOOK) out.writeByte(7).writeByte(12);
      out.writeBoolean(false);
    });
  }

  private MutableEntityPositionPacket absolute(int protocol, Server type, double x) {
    MutableEntityPositionPacket packet = WirePackets.createPlayPacket(type, protocol);
    packet.setEntityId(ID);
    packet.setPosition(new Position(x, 64, 3));
    return packet;
  }

  private List<TypedPacketContract> send(User user, Server type, PacketContract packet, boolean cancelled) {
    var event = new PacketSendEvent(user, type, packet, cancelled);
    return PacketEventBus.dispatch(event);
  }

  private void acknowledge(User user, List<TypedPacketContract> sent, Server type) {
    assertEquals(2, sent.size());
    assertEquals(type, sent.get(0).type());
    var reply = NativeFeedbackTestSupport.acknowledgement(user, sent.get(1));
    PacketEventBus.dispatch(reply);
    assertTrue(reply.isCancelled());
  }
}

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
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.mutable.MutableWorldBorderUpdate;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.world.border.MovingWorldBorder;
import io.netty.buffer.ByteBuf;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.function.Consumer;

import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.*;

final class WorldBorderFeedbackTest {
  @Test
  void acknowledgedTickBasedBordersUseThePreviousSizeUntilTheFinalTick() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new MovementDispatcher());
      for (int protocol : new int[]{774, 779}) {
        User user = client(protocol);
        var movement = user.meta().movement();
        var initialize = send(border(user, INITIALIZE_BORDER, 3, b -> b.writeDouble(0).writeDouble(0)
          .writeDouble(100).writeDouble(20).writeByte(4).writeByte(100).writeByte(5).writeByte(15)));
        movement.completeClientTick();
        acknowledge(initialize);
        assertEquals(50, movement.border().shape().outline().maxX);
        movement.completeClientTick();
        assertEquals(50, movement.border().shape().outline().maxX);
        movement.completeClientTick();
        assertEquals(40, movement.border().shape().outline().maxX);
        acknowledge(send(border(user, SET_BORDER_CENTER, 2, b -> b.writeDouble(2).writeDouble(0))));
        movement.completeClientTick();
        assertEquals(32, movement.border().shape().outline().maxX);
        movement.completeClientTick();
        assertEquals(12, movement.border().shape().outline().maxX);
        movement.completeClientTick();
        assertEquals(12, movement.border().shape().outline().maxX);
      }
    }
  }

  @Test
  void queuedBorderChangesApplyToTheLastAcknowledgedBorder() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new MovementDispatcher());
      for (int protocol : new int[]{47, 755, 777}) {
        User user = client(protocol);
        var movement = user.meta().movement();
        var original = movement.border();
        var initialize = send(border(user, INITIALIZE_BORDER, 3, b -> b.writeDouble(5).writeDouble(15)
          .writeDouble(40).writeDouble(160).writeByte(100).writeByte(70).writeByte(5).writeByte(15)));
        var center = border(user, SET_BORDER_CENTER, 2, b -> b.writeDouble(55).writeDouble(-6));
        Position mutableCenter = ((MutableWorldBorderUpdate) center.packet()).mutableCenter();
        var recenter = send(center);
        mutableCenter.setX(-55);
        var resize = send(border(user, SET_BORDER_SIZE, 0, b -> b.writeDouble(20.25)));
        var lerp = send(border(user, SET_BORDER_LERP_SIZE, 1, b -> b.writeDouble(8).writeDouble(12).writeByte(100)));

        assertSame(original, movement.border());
        acknowledge(initialize);
        assertEquals(new MovingWorldBorder(new Position(5, 0, 15), 40, 160, 100, 0, 70), movement.border());
        acknowledge(recenter);
        assertEquals(70, movement.border().shape().outline().maxX);
        assertEquals(14, movement.border().shape().outline().maxZ);
        acknowledge(resize);
        assertEquals(65.125, movement.border().shape().outline().maxX);
        assertEquals(4.125, movement.border().shape().outline().maxZ);
        acknowledge(lerp);
        assertEquals(new MovingWorldBorder(new Position(55, 0, -6), 8, 12, 100, 0, 70), movement.border());
        assertEquals(0, user.meta().connection().feedbackQueue().size());
      }
    }
  }

  @Test
  void cancelledBordersAndWarningsDoNotQueueFeedback() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new MovementDispatcher());
      for (int protocol : new int[]{47, 755, 777}) {
        User user = client(protocol);
        var original = user.meta().movement().border();
        var cancelled = border(user, SET_BORDER_SIZE, 0, b -> b.writeDouble(10), true);
        assertTrue(PacketEventBus.dispatch(cancelled).isEmpty());
        for (var warning : new PacketSendEvent[]{
          border(user, SET_BORDER_WARNING_DELAY, 4, b -> b.writeByte(15)),
          border(user, SET_BORDER_WARNING_DISTANCE, 5, b -> b.writeByte(5))
        }) {
          var sent = PacketEventBus.dispatch(warning);
          assertEquals(1, sent.size());
          assertSame(warning.packet(), sent.get(0));
        }
        assertSame(original, user.meta().movement().border());
        assertEquals(0, user.meta().connection().feedbackQueue().size());
      }
    }
  }

  private static PacketSendEvent border(User user, Server modernType, int legacyAction, Consumer<ByteBuf> payload) {
    return border(user, modernType, legacyAction, payload, false);
  }

  private static PacketSendEvent border(User user, Server modernType, int legacyAction, Consumer<ByteBuf> payload, boolean cancelled) {
    int protocol = user.protocolVersion();
    Server type = protocol < 755 ? WORLD_BORDER : modernType;
    Packet packet = roundTrip(CLIENTBOUND, type, protocol, b -> {
      if (protocol < 755) b.writeByte(legacyAction);
      payload.accept(b);
    });
    return new PacketSendEvent(user, packet, cancelled);
  }

  private static PacketReceiveEvent send(PacketSendEvent event) {
    var sent = PacketEventBus.dispatch(event);
    assertEquals(2, sent.size());
    assertSame(event.packet(), sent.get(0));
    NativeFeedbackTestSupport.assertFeedbackType(event.user().protocolVersion(), sent.get(1).type(), true);
    return NativeFeedbackTestSupport.acknowledgement(event.user(), sent.get(1));
  }

  private static void acknowledge(PacketReceiveEvent acknowledgement) {
    PacketEventBus.dispatch(acknowledgement);
    assertTrue(acknowledgement.isCancelled());
  }

  private static User client(int protocol) {
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    UUID id = UUID.randomUUID();
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getUniqueId" -> id;
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      default -> null;
    });
    var cache = BlockCaches.emptyCache();
    return UserFactory.createTestUserFor(player, (ignored, method) -> switch (method) {
      case "protocolVersion" -> protocol;
      case "blockCache" -> cache;
      default -> null;
    });
  }
}

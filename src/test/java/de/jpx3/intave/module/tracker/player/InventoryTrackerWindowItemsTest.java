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

package de.jpx3.intave.module.tracker.player;

import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.packet.contract.immutable.WindowBulkItemsPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.*;

final class InventoryTrackerWindowItemsTest {
  @Test
  void appliesEachInventorySnapshotOnlyAfterItsNativeAcknowledgement() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      feedback.linker.linkSubscriptionsIn(new InventoryTracker());
      for (int protocol : new int[]{47, 777}) {
        User user = client(protocol);
        var inventory = user.meta().inventory();
        inventory.setItems(List.of("DIAMOND"));

        var cancelled = contents(user, 0, "stone", true);
        assertTrue(PacketEventBus.dispatch(cancelled).isEmpty());
        var otherWindow = contents(user, 1, "stone");
        assertEquals(List.of(otherWindow.typedPacket()), PacketEventBus.dispatch(otherWindow));
        assertEquals(0, user.meta().connection().feedbackQueue().size());

        var first = send(contents(user, 0, "stone"));
        String nextItem = protocol == 47 ? "apple" : "totem_of_undying";
        var second = send(contents(user, 0, nextItem));
        assertEquals(List.of("DIAMOND"), inventory.items());

        PacketEventBus.dispatch(first);
        assertTrue(first.isCancelled());
        assertEquals(List.of("AIR", "STONE"), inventory.items());
        PacketEventBus.dispatch(second);
        assertTrue(second.isCancelled());
        assertEquals(List.of("AIR", protocol == 47 ? "APPLE" : "TOTEM_OF_UNDYING"), inventory.items());
        assertEquals(0, user.meta().connection().feedbackQueue().size());
      }
    }
  }

  private static PacketReceiveEvent send(PacketSendEvent event) {
    var sent = PacketEventBus.dispatch(event);
    assertEquals(2, sent.size());
    assertSame(event.packet(), sent.get(0).contract());
    assertEquals(event.user().protocolVersion() < 755 ? TRANSACTION_OUT : PING, sent.get(1).type());
    return NativeFeedbackTestSupport.acknowledgement(event.user(), sent.get(1));
  }

  private static PacketSendEvent contents(User user, int containerId, String item) {
    return contents(user, containerId, item, false);
  }

  private static PacketSendEvent contents(User user, int containerId, String item, boolean cancelled) {
    int protocol = user.protocolVersion();
    var stacks = ItemStack.codecFor(protocol);
    WindowBulkItemsPacket packet = roundTrip(CLIENTBOUND, WINDOW_ITEMS, protocol, out -> {
      if (protocol == 47) {
        out.writeByte(containerId).writeShort(2);
      } else {
        VARINT.encode(out, containerId);
        VARINT.encode(out, 0);
        VARINT.encode(out, 2);
      }
      stacks.encode(out, null);
      stacks.encode(out, new ItemStack(MinecraftKey.withDefaultNamespace(item), 1, protocol));
      if (protocol >= 756) stacks.encode(out, null);
    });
    return new PacketSendEvent(user, WINDOW_ITEMS, packet, cancelled);
  }

  private static User client(int protocol) {
    var world = FakeWorldFactory.createWorld((name, args) -> null);
    UUID id = UUID.randomUUID();
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, 0, 64, 0);
      case "getUniqueId" -> id;
      default -> null;
    });
    return UserFactory.createTestUserFor(player, protocol);
  }
}

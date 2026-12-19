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

package de.jpx3.intave.check.interaction.inventory;

import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.UserFactory;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.packet.contract.PacketType.Client.CLOSE_WINDOW;
import static de.jpx3.intave.packet.contract.PacketType.Server.OPEN_WINDOW;
import static org.junit.jupiter.api.Assertions.*;

final class RegrDelayAnalyzerPacketTest {
  @Test
  void resetsCursorOnlyOnAcknowledgedOpenAndAcceptedClose() throws Exception {
    try (var feedback = new NativeFeedbackTestSupport()) {
      var analyzer = new RegrDelayAnalyzer(null) {
        @Override public boolean enabled() { return true; }
      };
      feedback.linker.linkSubscriptionsIn(analyzer);
      var lastClick = RegrDelayAnalyzer.ClickDelayMeta.class.getDeclaredField("lastClickedTimestamp");
      lastClick.setAccessible(true);
      var world = FakeWorldFactory.createWorld((name, args) -> null);
      var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
        case "getWorld" -> world;
        case "getLocation" -> new Location(world, 0, 64, 0);
        default -> null;
      });
      for (int protocol : new int[]{47, 777}) {
        var user = UserFactory.createTestUserFor(player, protocol);
        var meta = analyzer.metaOf(user);
        lastClick.setLong(meta, 100);
        var open = new PacketSendEvent(user, WirePackets.createPlayPacket(OPEN_WINDOW, protocol));
        assertTrue(PacketEventBus.dispatch(new PacketSendEvent(user, open.packet(), true)).isEmpty());
        var sent = PacketEventBus.dispatch(open);
        assertEquals(2, sent.size());
        assertSame(open.packet(), sent.get(0));
        assertEquals(100, lastClick.getLong(meta));
        PacketEventBus.dispatch(NativeFeedbackTestSupport.acknowledgement(user, sent.get(1)));
        assertEquals(0, lastClick.getLong(meta));
        lastClick.setLong(meta, 200);
        var close = new PacketReceiveEvent(user, WirePackets.createPlayPacket(CLOSE_WINDOW, protocol));
        PacketEventBus.dispatch(new PacketReceiveEvent(user, close.packet(), true));
        assertEquals(200, lastClick.getLong(meta));
        PacketEventBus.dispatch(close);
        assertEquals(0, lastClick.getLong(meta));
      }
    }
  }
}

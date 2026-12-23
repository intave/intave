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

package de.jpx3.intave.command;

import de.jpx3.intave.packet.contract.immutable.TabCompleteResponsePacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.tabcomplete.TabCompleteResponseWirePacket;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.util.List;

import static de.jpx3.intave.command.PlayerInfoCompletion.prefix;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static org.junit.jupiter.api.Assertions.*;

final class PlayerInfoCompletionTest {
  @Test
  void onlyCompleteTheFirstInfoArgumentAfterThreeLiteralCharacters() {
    assertEquals("StE", prefix("/intave info StE", false));
    assertEquals("A_b", prefix("iac info A_b", true));
    assertEquals("Steve", prefix("/intave:IAC INFO Steve", true));
    assertNull(prefix("intave info ABC", false));
    assertNull(prefix("/intave info AB", true));
    assertNull(prefix("/intave info Alex 123", true));
    assertNull(prefix("/intave info Alex ", true));
    assertNull(prefix("/intave info A%B", true));
    assertNull(prefix("/intave history Alex", true));
    assertNull(prefix("/other info Alex", true));
  }

  @Test
  void legacyAndModernRepliesKeepNamesAndModernTransactionAndRange() {
    var request = new PlayerInfoCompletion.Pending(1088, 13, "ste");
    var matches = request.filter(List.of("Steve", "Another", "steve_01", "steve bad"));
    assertEquals(List.of("Steve", "steve_01"), matches);
    for (int version : new int[]{47, 393, 765, 769}) {
      var packet = TabCompleteResponseWirePacket.reply(version, request.transaction, request.start, request.prefix.length(), matches);
      var buffer = Unpooled.buffer();
      try {
        WirePackets.encodePacket(PLAY, packet, version, buffer);
        TabCompleteResponsePacket decoded = WirePackets.decodePacket(CLIENTBOUND, PLAY, version, buffer);
        assertEquals(matches, decoded.suggestions());
        assertEquals(version < 393 ? 0 : 1088, decoded.transactionId());
        assertEquals(version < 393 ? -1 : 13, decoded.replacementStart());
        assertEquals(version < 393 ? -1 : 3, decoded.replacementLength());
      } finally {
        buffer.release();
      }
    }
  }
}

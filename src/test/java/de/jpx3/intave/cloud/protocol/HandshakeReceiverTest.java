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

package de.jpx3.intave.cloud.protocol;

import ac.intave.cloud.protocol.packets.base.ServerboundHello;
import de.jpx3.intave.cloud.Session;
import de.jpx3.intave.cloud.protocol.pipeline.HandshakeReceiver;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class HandshakeReceiverTest {
  @Test
  void advertisesStoreCommandReportsAndBroadcasts() {
    Session session = new Session(new CloudToken("localhost", 1234, new byte[]{1}));
    EmbeddedChannel channel = new EmbeddedChannel(new HandshakeReceiver(session));
    try {
      ServerboundHello hello = assertInstanceOf(ServerboundHello.class, channel.readOutbound());
      assertTrue(hello.clientboundProtocol().containsKey("STORE_GET_RESPONSE"));
      assertTrue(hello.serverboundProtocol().containsKey("STORE_GET_REQUEST"));
      assertTrue(hello.serverboundProtocol().containsKey("STORE_SET_REQUEST"));
      assertTrue(hello.serverboundProtocol().containsKey("ICER"));
      assertTrue(hello.serverboundProtocol().containsKey("BROADCAST"));
    } finally {
      channel.finishAndReleaseAll();
    }
  }
}

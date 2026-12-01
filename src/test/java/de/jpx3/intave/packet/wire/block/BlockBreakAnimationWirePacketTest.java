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

package de.jpx3.intave.packet.wire.block;

import de.jpx3.intave.packet.contract.mutable.MutableBlockBreakAnimationPacket;
import de.jpx3.intave.share.BlockPosition;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Server.BLOCK_BREAK_ANIMATION;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.encodePayload;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.*;

final class BlockBreakAnimationWirePacketTest {
  @Test
  void clearingTheAnimationPreservesTheBreakerAndPackedPosition() {
    BlockPosition target = new BlockPosition(-17, 64, 33);
    for (int protocol : new int[]{47, 404, 477, 777}) {
      MutableBlockBreakAnimationPacket packet = roundTrip(CLIENTBOUND, BLOCK_BREAK_ANIMATION, protocol, out -> {
        VARINT.encode(out, 357);
        (protocol < 477 ? BlockPosition.LEGACY_STREAM_CODEC : BlockPosition.WIRE_STREAM_CODEC).encode(out, target);
        out.writeByte(255);
      });
      assertEquals(255, packet.progress());
      assertFalse(packet.couldHaveBeenMutated());
      packet.setProgress(11);
      assertTrue(packet.couldHaveBeenMutated());
      MutableBlockBreakAnimationPacket cleared = roundTrip(CLIENTBOUND, BLOCK_BREAK_ANIMATION, protocol,
        out -> encodePayload(packet, out));
      assertEquals(357, cleared.entityId());
      assertEquals(target, cleared.blockPosition());
      assertEquals(11, cleared.progress());
    }
  }
}

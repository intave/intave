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

import de.jpx3.intave.packet.contract.mutable.MutableBlockActionPacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.MinecraftKey;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Server.BLOCK_ACTION;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

final class BlockActionWirePacketTest {
  private static final BlockPosition POSITION = new BlockPosition(-21, 74, -316);

  @Test
  void readsAndWritesBothPositionLayoutsAndUnsignedBytesOnEveryProtocol() {
    for (int protocol : registry(CLIENTBOUND).supportedProtocolVersions()) {
      var packet = decode(protocol, 1);
      assertEquals(POSITION, packet.blockPosition());
      assertEquals(255, packet.action());
      assertEquals(192, packet.data());
      assertEquals("minecraft:stone", packet.blockType().fullKey());
      assertFalse(packet.couldHaveBeenMutated());
    }
  }

  @Test
  void resolvesBlockIdsAgainstTheClientsRegistryInBothDirections() {
    assertBlock(47, 33, "piston");
    assertBlock(47, 35, "wool");
    assertBlock(315, 229, "purple_shulker_box");
    assertBlock(393, 561, "tube_coral");
    assertBlock(401, 561, "dead_tube_coral");
    assertBlock(404, 493, "purple_shulker_box");
    assertBlock(477, 512, "purple_shulker_box");
    assertBlock(755, 534, "purple_shulker_box");
    assertBlock(768, 645, "purple_shulker_box");
    assertBlock(776, 688, "purple_shulker_box");
    assertBlock(777, 746, "purple_shulker_box");
    assertBlock(777, 149, "piston");
  }

  @Test
  void preservesUnrecognizedIdsAndHonorsTheLegacyTwelveBitMask() {
    assertEquals("piston", decode(340, 4096 + 33).blockType().path());
    assertNull(decode(393, 4096 + 33).blockType());
    assertNull(decode(47, 229).blockType());
    assertNull(decode(777, 9000).blockType());
    var packet = decode(47, 33);
    assertThrows(IllegalArgumentException.class,
      () -> packet.setBlockType(MinecraftKey.withDefaultNamespace("purple_shulker_box")));
    assertEquals("piston", packet.blockType().path());
  }

  private static MutableBlockActionPacket decode(int protocol, int id) {
    return roundTrip(CLIENTBOUND, BLOCK_ACTION, protocol, out -> {
      if (protocol == 5) out.writeInt(-21).writeShort(74).writeInt(-316);
      else out.writeLong(packedPosition(protocol));
      out.writeByte(255).writeByte(192);
      VARINT.encode(out, id);
    });
  }

  private static long packedPosition(int protocol) {
    long x = -21 & 0x3ffffffL, z = -316 & 0x3ffffffL;
    return protocol < 477 ? (x << 38) | (74L << 26) | z : (x << 38) | (z << 12) | 74;
  }

  private static void assertBlock(int protocol, int id, String name) {
    MinecraftKey key = MinecraftKey.withDefaultNamespace(name);
    assertEquals(key, decode(protocol, id).blockType());
    MutableBlockActionPacket packet = WirePackets.createPlayPacket(BLOCK_ACTION, protocol);
    packet.setBlockType(key);
    packet.setBlockPosition(POSITION);
    packet.setAction(200);
    packet.setData(254);
    assertTrue(packet.couldHaveBeenMutated());
    var out = Unpooled.buffer();
    try {
      encodePayload(packet, out);
      assertEquals(packedPosition(protocol), out.readLong());
      assertEquals(200, out.readUnsignedByte());
      assertEquals(254, out.readUnsignedByte());
      assertEquals(id, VARINT.decode(out));
      assertFalse(out.isReadable());
    } finally {
      out.release();
    }
  }
}

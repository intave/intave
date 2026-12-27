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

import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.packet.contract.mutable.MutableBlockActionPacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.BlockPosition;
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
      assertSame(protocol >= 47 && protocol < 393 ? null : Material.STONE, packet.blockType());
      assertFalse(packet.couldHaveBeenMutated());
    }
  }

  @Test
  void resolvesBlockIdsAgainstTheClientsRegistryInBothDirections() {
    assertBlock(47, 33, Material.PISTON);
    assertBlock(47, 144, Material.SKULL);
    assertBlock(315, 229, Material.PURPLE_SHULKER_BOX);
    assertBlock(393, 561, Material.TUBE_CORAL);
    assertBlock(401, 561, Material.DEAD_TUBE_CORAL);
    assertBlock(404, 493, Material.PURPLE_SHULKER_BOX);
    assertBlock(477, 512, Material.PURPLE_SHULKER_BOX);
    assertBlock(755, 534, Material.PURPLE_SHULKER_BOX);
    assertBlock(768, 645, Material.PURPLE_SHULKER_BOX);
    assertBlock(776, 688, Material.PURPLE_SHULKER_BOX);
    assertBlock(777, 746, Material.PURPLE_SHULKER_BOX);
    assertBlock(777, 149, Material.PISTON);
  }

  @Test
  void preservesTheBlockIdWhenThePacketLacksVariantMetadata() {
    assertNull(decode(47, 35).blockType());
    MutableBlockActionPacket packet = decode(47, 33);
    packet.setBlockType(Material.RED_WOOL);
    assertNull(packet.blockType());
    var out = Unpooled.buffer();
    try {
      encodePayload(packet, out);
      assertEquals(packedPosition(47), out.readLong());
      assertEquals(255, out.readUnsignedByte());
      assertEquals(192, out.readUnsignedByte());
      assertEquals(35, VARINT.decode(out));
      assertFalse(out.isReadable());
    } finally {
      out.release();
    }
  }

  @Test
  void preservesUnrecognizedIdsAndHonorsTheLegacyTwelveBitMask() {
    assertSame(Material.PISTON, decode(340, 4096 + 33).blockType());
    assertNull(decode(393, 4096 + 33).blockType());
    assertNull(decode(47, 229).blockType());
    assertNull(decode(777, 9000).blockType());
    var packet = decode(47, 33);
    assertThrows(IllegalArgumentException.class,
      () -> packet.setBlockType(Material.PURPLE_SHULKER_BOX));
    assertSame(Material.PISTON, packet.blockType());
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

  private static void assertBlock(int protocol, int id, Material material) {
    assertSame(material, decode(protocol, id).blockType());
    MutableBlockActionPacket packet = WirePackets.createPlayPacket(BLOCK_ACTION, protocol);
    packet.setBlockType(material);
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

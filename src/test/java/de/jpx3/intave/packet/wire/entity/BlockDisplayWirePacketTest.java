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

package de.jpx3.intave.packet.wire.entity;

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.packet.contract.immutable.EntitySpawnData;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.ChatComponent;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.UUID;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.registry;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class BlockDisplayWirePacketTest {
  private static final List<Integer> DISPLAY_PROTOCOLS = registry(CLIENTBOUND).supportedProtocolVersions().stream()
    .filter(protocol -> protocol >= 762)
    .toList();

  @Test
  void followingPanelsAndLabelsInterpolateOverOneTickWhereSupported() {
    for (int protocol : DISPLAY_PROTOCOLS) {
      ByteBuf buf = Unpooled.buffer();
      try {
        var spawn = (EntitySpawnData) EntitySpawnWirePacket.textDisplay(protocol, -7, UUID.randomUUID(), Position.of(0, 64, 0));
        var panel = EntityMetadataWirePacket.billboardPanel(protocol, -7, ChatComponent.legacy("Map"), 0, 0, -2, 1);
        var label = EntityMetadataWirePacket.billboardLabel(protocol, -7, "Cursor", 0, 0, -1.6f, 1);
        var key = EntityMetadataWirePacket.seeThroughPanel(protocol, -7, ChatComponent.legacy("W"), 0, 0, -2, 1, 0xFF167456);
        for (var packet : List.of(panel, label, key)) {
          buf.clear();
          WirePackets.encodePacket(PLAY, packet, protocol, buf);
          EntityMetadataEntries decoded = WirePackets.decodePacket(CLIENTBOUND, PLAY, protocol, buf);
          var fields = new HashMap<String, Object>();
          decoded.collectMetadata(protocol, spawn.typeData(), (index, field, value, description) -> fields.put(field.name, value));
          assertEquals(protocol >= 764 ? 1 : null, fields.get("pos_rot_interpolation_duration"));
          assertEquals(packet == key ? 0x02 : 0, (byte) fields.get("style_flags") & 0x02);
        }
      } finally {
        buf.release();
      }
    }
  }

  @Test
  void flatPanelPixelsCoverTheSameRectangleAcrossTextDisplayVersions() {
    for (int protocol : DISPLAY_PROTOCOLS) {
      ByteBuf buf = Unpooled.buffer();
      try {
        WirePackets.encodePacket(PLAY, EntityMetadataWirePacket.billboardRectangle(protocol, -7, 0xff8b8b8b,
          -0.5f, 0.25f, -1.6f, 0.8f, 0.6f), protocol, buf);
        VARINT.decode(buf);
        assertEquals(-7, VARINT.decode(buf));
        int shift = protocol >= 764 ? 1 : 0;
        assertEquals(10 + shift, buf.readUnsignedByte());
        VARINT.decode(buf);
        var translate = RawVector3d.FLOAT_STREAM_CODEC.decode(buf);
        assertEquals(11 + shift, buf.readUnsignedByte());
        VARINT.decode(buf);
        var scale = RawVector3d.FLOAT_STREAM_CODEC.decode(buf);
        // Project the background vertices used by the client's TextDisplayRenderer.
        assertEquals(-0.5, translate.x() - 2 * 0.025 * scale.x(), 0.00001);
        assertEquals(0.3, translate.x() + 3 * 0.025 * scale.x(), 0.00001);
        assertEquals(0.25, translate.y(), 0.00001);
        assertEquals(0.85, translate.y() + (protocol >= 768 ? 10 : 11) * 0.025 * scale.y(), 0.00001);
        assertEquals(14 + shift, buf.readUnsignedByte());
        VARINT.decode(buf);
        assertEquals(3, buf.readUnsignedByte());
        assertEquals(15 + shift, buf.readUnsignedByte());
        VARINT.decode(buf);
        assertEquals(0xf000f0, VARINT.decode(buf));
        assertPositionInterpolation(buf, protocol);
        assertEquals(22 + shift, buf.readUnsignedByte());
        VARINT.decode(buf);
        assertEquals("\" \"", (protocol < 765 ? ChatComponent.JSON_CODEC : ChatComponent.NBT_CODEC).decode(buf).json());
        assertEquals(24 + shift, buf.readUnsignedByte());
        VARINT.decode(buf);
        assertEquals(0xff8b8b8b, VARINT.decode(buf));
        assertEquals(255, buf.readUnsignedByte());
      } finally {
        buf.release();
      }
    }
  }

  @Test
  void writesTheGuiModelWithTheTrackedItemAndItsMetadataAcrossDisplayProtocols() {
    for (int protocol : DISPLAY_PROTOCOLS) {
      var stack = new ItemStack(MinecraftKey.withDefaultNamespace("player_head"), 13, protocol);
      stack.setSkullOwnerName("InventoryTest");
      ByteBuf buf = Unpooled.buffer();
      try {
        WirePackets.encodePacket(PLAY, EntitySpawnWirePacket.itemDisplay(protocol, -7, UUID.randomUUID(), Position.of(1, 2, 3)), protocol, buf);
        EntitySpawnData spawn = WirePackets.decodePacket(CLIENTBOUND, PLAY, protocol, buf);
        assertEquals("item_display", spawn.entityType().path());
        buf.clear();
        WirePackets.encodePacket(PLAY, EntityMetadataWirePacket.billboardItem(protocol, -7, stack, -0.5f, 0.25f, -1.5f, 0.15f), protocol, buf);
        VARINT.decode(buf);
        assertEquals(-7, VARINT.decode(buf));
        int shift = protocol >= 764 ? 1 : 0;
        assertEquals(10 + shift, buf.readUnsignedByte());
        VARINT.decode(buf);
        assertEquals(-0.5f, buf.readFloat());
        assertEquals(0.25f, buf.readFloat());
        assertEquals(-1.5f, buf.readFloat());
        assertEquals(11 + shift, buf.readUnsignedByte());
        VARINT.decode(buf);
        for (int axis = 0; axis < 3; axis++) assertEquals(0.15f, buf.readFloat());
        assertEquals(14 + shift, buf.readUnsignedByte());
        VARINT.decode(buf);
        assertEquals(3, buf.readByte());
        assertEquals(15 + shift, buf.readUnsignedByte());
        VARINT.decode(buf);
        assertEquals(0xF000F0, VARINT.decode(buf));
        assertPositionInterpolation(buf, protocol);
        assertEquals(13 + shift, buf.readUnsignedByte());
        VARINT.decode(buf);
        buf.skipBytes(16);
        assertEquals(22 + shift, buf.readUnsignedByte());
        assertEquals(7, VARINT.decode(buf));
        var decoded = ItemStack.codecFor(protocol).decode(buf);
        assertEquals(stack.type(), decoded.type());
        assertEquals(stack.amount(), decoded.amount());
        assertEquals(stack.skullOwnerName(), decoded.skullOwnerName());
        assertEquals(23 + shift, buf.readUnsignedByte());
        assertEquals(0, VARINT.decode(buf));
        assertEquals(6, buf.readByte());
        assertEquals(255, buf.readUnsignedByte());
        assertFalse(buf.isReadable());
      } finally {
        buf.release();
      }
    }
  }

  private static void assertPositionInterpolation(ByteBuf buf, int protocol) {
    if (protocol >= 764) {
      assertEquals(10, buf.readUnsignedByte());
      assertEquals(1, VARINT.decode(buf)); // Integer serializer
      assertEquals(1, VARINT.decode(buf)); // Duration in ticks
    }
  }

  @Test
  void writesReadableBillboardTextForEveryDisplayProtocol() {
    String text = "oak_stairs\nfacing=east, half=bottom";
    for (int protocol : DISPLAY_PROTOCOLS) {
      ByteBuf buf = Unpooled.buffer();
      try {
        WirePackets.encodePacket(PLAY, EntitySpawnWirePacket.textDisplay(protocol, -99, UUID.randomUUID(), Position.of(1, 2, 3)), protocol, buf);
        EntitySpawnData spawn = WirePackets.decodePacket(CLIENTBOUND, PLAY, protocol, buf);
        assertEquals("text_display", spawn.entityType().path());
        assertEquals(-99, spawn.entityId());
        buf.clear();
        WirePackets.encodePacket(PLAY, EntityMetadataWirePacket.textDisplay(protocol, -99, text), protocol, buf);
        VARINT.decode(buf);
        assertEquals(-99, VARINT.decode(buf));
        int shift = protocol >= 764 ? 1 : 0;
        assertEquals(11 + shift, buf.readUnsignedByte());
        VARINT.decode(buf);
        assertEquals(0.55f, buf.readFloat());
        assertEquals(0.55f, buf.readFloat());
        assertEquals(0.55f, buf.readFloat());
        assertEquals(14 + shift, buf.readUnsignedByte());
        assertEquals(0, VARINT.decode(buf));
        assertEquals(3, buf.readByte());
        assertEquals(15 + shift, buf.readUnsignedByte());
        assertEquals(1, VARINT.decode(buf));
        assertEquals(0xF000F0, VARINT.decode(buf));
        assertEquals(22 + shift, buf.readUnsignedByte());
        assertEquals(5, VARINT.decode(buf));
        assertEquals(ChatComponent.legacy(text).json(), (protocol < 765 ? ChatComponent.JSON_CODEC : ChatComponent.NBT_CODEC).decode(buf).json());
        assertEquals(23 + shift, buf.readUnsignedByte());
        assertEquals(1, VARINT.decode(buf));
        assertEquals(240, VARINT.decode(buf));
        assertEquals(26 + shift, buf.readUnsignedByte());
        assertEquals(0, VARINT.decode(buf));
        assertEquals(0x08, buf.readUnsignedByte());
        assertEquals(255, buf.readUnsignedByte());
        assertFalse(buf.isReadable());
      } finally {
        buf.release();
      }
    }
  }

  @Test
  void writesTheClientEntityTypeTransformAndBlockState() {
    UUID uuid = UUID.randomUUID();
    int[] vectorSerializers = {26, 26, 26, 26, 29, 29, 29, 29, 33, 33, 33, 34, 35, 39, 39, 39};
    for (int protocol = 762; protocol <= 777; protocol++) {
      ByteBuf buf = Unpooled.buffer();
      try {
        WirePackets.encodePacket(PLAY, EntitySpawnWirePacket.blockDisplay(protocol, -1000, uuid, Position.of(-3.5, 65, 10.25)), protocol, buf);
        VARINT.decode(buf);
        assertEquals(-1000, VARINT.decode(buf));
        assertEquals(uuid, new UUID(buf.readLong(), buf.readLong()));
        assertEquals(protocol < 766 ? 8 : protocol < 768 ? 9 : 15, VARINT.decode(buf));
        assertEquals(-3.5, buf.readDouble());
        assertEquals(65, buf.readDouble());
        assertEquals(10.25, buf.readDouble());
        assertEquals(protocol < 773 ? 10 : 5, buf.readableBytes());
        while (buf.isReadable()) assertEquals(0, buf.readByte());

        buf.clear();
        Material material = Material.ORANGE_CONCRETE;
        int state = Blocks.forProtocol(protocol).defaultStateId(material);
        WirePackets.encodePacket(PLAY, EntityMetadataWirePacket.orientedBlockDisplay(protocol, -1000, state,
          new RawVector3d(0.5, 0.25, -0.5), 0.02f, 1.75f, 0.02f, 0.5f, -0.5f, 0.5f, 0.5f), protocol, buf);
        VARINT.decode(buf);
        assertEquals(-1000, VARINT.decode(buf));
        assertEquals(protocol < 764 ? 11 : 12, buf.readUnsignedByte());
        assertEquals(vectorSerializers[protocol - 762], VARINT.decode(buf));
        assertEquals(0.02f, buf.readFloat());
        assertEquals(1.75f, buf.readFloat());
        assertEquals(0.02f, buf.readFloat());
        assertEquals(protocol < 764 ? 15 : 16, buf.readUnsignedByte());
        assertEquals(1, VARINT.decode(buf));
        assertEquals(0xF000F0, VARINT.decode(buf));
        assertEquals(protocol < 764 ? 22 : 23, buf.readUnsignedByte());
        assertEquals(14, VARINT.decode(buf));
        assertEquals(material, Blocks.forProtocol(protocol).stateById(VARINT.decode(buf)).material());
        assertEquals(protocol < 764 ? 10 : 11, buf.readUnsignedByte());
        assertEquals(vectorSerializers[protocol - 762], VARINT.decode(buf));
        assertEquals(0.5f, buf.readFloat());
        assertEquals(0.25f, buf.readFloat());
        assertEquals(-0.5f, buf.readFloat());
        assertEquals(protocol < 764 ? 12 : 13, buf.readUnsignedByte());
        assertEquals(vectorSerializers[protocol - 762] + 1, VARINT.decode(buf));
        assertEquals(0.5f, buf.readFloat());
        assertEquals(-0.5f, buf.readFloat());
        assertEquals(0.5f, buf.readFloat());
        assertEquals(0.5f, buf.readFloat());
        assertEquals(255, buf.readUnsignedByte());
        assertFalse(buf.isReadable());

        buf.clear();
        WirePackets.encodePacket(PLAY, EntityMetadataWirePacket.blockDisplayTransform(protocol, -1000,
          -0.5f, 0, 1, 0.02f, 1.75f, 0.02f), protocol, buf);
        VARINT.decode(buf);
        assertEquals(-1000, VARINT.decode(buf));
        assertEquals(protocol < 764 ? 10 : 11, buf.readUnsignedByte());
        assertEquals(vectorSerializers[protocol - 762], VARINT.decode(buf));
        assertEquals(-0.5f, buf.readFloat());
        assertEquals(0, buf.readFloat());
        assertEquals(1, buf.readFloat());
        assertEquals(protocol < 764 ? 11 : 12, buf.readUnsignedByte());
        assertEquals(vectorSerializers[protocol - 762], VARINT.decode(buf));
        assertEquals(0.02f, buf.readFloat());
        assertEquals(1.75f, buf.readFloat());
        assertEquals(0.02f, buf.readFloat());
        assertEquals(255, buf.readUnsignedByte());
        assertFalse(buf.isReadable());
      } finally {
        buf.release();
      }
    }
  }
}

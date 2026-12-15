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

package de.jpx3.intave.packet.wire;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.StringTag;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.wire.chat.TitleWirePacket;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.share.ChatComponent;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.util.function.Consumer;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.*;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static org.junit.jupiter.api.Assertions.*;

final class TitleWirePacketTest {
  @Test
  void titleOperationsUseTheRecipientsWireFormat() {
    String json = "{\"text\":\"Ready!\",\"color\":\"gold\"}";
    ChatComponent text = ChatComponent.json(json);
    CompoundTag tag = new CompoundTag();
    tag.put("text", new StringTag("Ready!"));
    tag.put("color", new StringTag("gold"));

    for (int protocol : PacketTypeRegistries.clientbound().supportedProtocolVersions()) {
      if (protocol == 5) {
        assertEquals(-1, PacketTypeRegistries.clientbound().idOf(PLAY, TITLE, protocol));
        assertThrows(IllegalArgumentException.class, () -> TitleWirePacket.title(protocol, text));
        continue;
      }
      Consumer<ByteBuf> component = out -> {
        if (protocol < 765) VARINT_STRING.encode(out, json);
        else TRUSTED_TAG.encode(out, tag);
      };
      assertOperation(protocol, TitleWirePacket.title(protocol, text), SET_TITLE_TEXT, 0, component);
      assertOperation(protocol, TitleWirePacket.subtitle(protocol, text), SET_SUBTITLE_TEXT, 1, component);
      int times = protocol < 315 ? 2 : 3;
      assertOperation(protocol, TitleWirePacket.animation(protocol, -1, 42, 3), SET_TITLES_ANIMATION, times,
        out -> out.writeInt(-1).writeInt(42).writeInt(3));
      for (boolean reset : new boolean[]{false, true}) {
        assertOperation(protocol, TitleWirePacket.clear(protocol, reset), CLEAR_TITLES, reset ? times + 2 : times + 1,
          out -> { if (protocol >= 755) out.writeBoolean(reset); });
      }
    }
  }

  @Test
  void legacyTitleJsonLimitIncreasesInOneThirteen() {
    ChatComponent atLimit = ChatComponent.legacy("a".repeat(32765)); // The JSON quotes occupy two characters.
    ChatComponent overLimit = ChatComponent.legacy("a".repeat(32766));
    for (int protocol : new int[]{47, 340}) {
      assertOperation(protocol, TitleWirePacket.title(protocol, atLimit), SET_TITLE_TEXT, 0,
        out -> VARINT_STRING.encode(out, atLimit.json()));
      ByteBuf encoded = Unpooled.buffer();
      try {
        assertThrows(IllegalArgumentException.class,
          () -> WirePackets.encodePacket(PLAY, TitleWirePacket.subtitle(protocol, overLimit), protocol, encoded));
        assertFalse(encoded.isReadable());
      } finally {
        encoded.release();
      }
    }
    assertOperation(393, TitleWirePacket.subtitle(393, overLimit), SET_SUBTITLE_TEXT, 1,
      out -> stringCodec(262144).encode(out, overLimit.json()));
  }

  private static void assertOperation(int protocol, Packet operation, Server dedicatedType, int legacyAction,
                                      Consumer<ByteBuf> payload) {
    Server type = protocol < 755 ? TITLE : dedicatedType;
    assertEquals(type, operation.type());
    ByteBuf expected = Unpooled.buffer(), encoded = Unpooled.buffer();
    try {
      VARINT.encode(expected, PacketTypeRegistries.clientbound().idOf(PLAY, type, protocol));
      if (protocol < 755) VARINT.encode(expected, legacyAction);
      payload.accept(expected);
      WirePackets.encodePacket(PLAY, operation, protocol, encoded);
      assertEquals(expected, encoded, dedicatedType + " on " + protocol);
      var decoded = WirePackets.decodePacket(CLIENTBOUND, PLAY, protocol, expected);
      assertNotNull(decoded);
      WirePackets.encodePacket(PLAY, decoded, protocol, encoded.clear());
      assertEquals(expected, encoded, "round trip on " + protocol);
    } finally {
      expected.release();
      encoded.release();
    }
  }
}

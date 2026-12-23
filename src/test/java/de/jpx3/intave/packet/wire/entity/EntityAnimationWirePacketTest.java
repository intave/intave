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

import de.jpx3.intave.packet.contract.immutable.HurtAnimationPacket;
import de.jpx3.intave.packet.contract.immutable.SwingAnimationPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityAnimationPacket;
import de.jpx3.intave.share.PlayerHand;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Server.ANIMATION;
import static de.jpx3.intave.packet.contract.PacketType.Server.HURT_ANIMATION;
import static de.jpx3.intave.packet.contract.PacketType.Server.SWING_ANIMATION;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.assertUnsupported;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.encodePayload;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static de.jpx3.intave.share.EntityAnimation.CRIT_MAGIC;
import static de.jpx3.intave.share.EntityAnimation.SWING;
import static org.junit.jupiter.api.Assertions.*;

final class EntityAnimationWirePacketTest {
  @Test
  void directionalHurtAnimationStartsAtProtocol762() {
    assertUnsupported(CLIENTBOUND, HURT_ANIMATION, 761);
    for (int protocol : new int[]{762, 778}) {
      HurtAnimationPacket packet = roundTrip(CLIENTBOUND, HURT_ANIMATION, protocol, bytes -> {
        VARINT.encode(bytes, 301);
        bytes.writeFloat(-37.5F);
      });
      assertEquals(301, packet.entityId());
      assertEquals(-37.5F, packet.yaw());
    }
  }

  @Test
  void dedicatedSwingCarriesTheHandAnimationAndDurationFromProtocol777() {
    assertUnsupported(CLIENTBOUND, SWING_ANIMATION, 776);
    for (int protocol : new int[]{777, 778}) {
      SwingAnimationPacket packet = roundTrip(CLIENTBOUND, SWING_ANIMATION, protocol, bytes -> {
        VARINT.encode(bytes, 301);
        bytes.writeByte(1).writeByte(2);
        VARINT.encode(bytes, 200);
      });
      assertEquals(301, packet.entityId());
      assertEquals(PlayerHand.OFF_HAND, packet.hand());
      assertEquals(SwingAnimationPacket.Animation.STAB, packet.animation());
      assertEquals(200, packet.duration());
    }
  }

  @Test
  void unknownActionsSurviveEntityEditsAndKnownActionsUseTheClientIds() {
    for (int protocol : new int[]{47, 776, 777}) {
      MutableEntityAnimationPacket packet = roundTrip(CLIENTBOUND, ANIMATION, protocol,
        b -> b.writeByte(12).writeByte(255));
      assertNull(packet.animation());
      packet.setEntityId(300);
      var bytes = Unpooled.buffer();
      try {
        encodePayload(packet, bytes);
        assertEquals(300, VARINT.decode(bytes));
        assertEquals(255, bytes.readUnsignedByte());

        packet.setAnimation(CRIT_MAGIC);
        encodePayload(packet, bytes);
        assertEquals(300, VARINT.decode(bytes));
        assertEquals(protocol == 777 ? 2 : 5, bytes.readUnsignedByte());
        assertFalse(bytes.isReadable());
        if (protocol == 777) {
          assertThrows(IllegalArgumentException.class, () -> packet.setAnimation(SWING));
          assertEquals(CRIT_MAGIC, packet.animation());
        }
      } finally {
        bytes.release();
      }
    }
  }
}

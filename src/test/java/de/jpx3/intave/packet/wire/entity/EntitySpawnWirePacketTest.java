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

import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.immutable.EntitySpawnData;
import de.jpx3.intave.packet.contract.immutable.NamedEntitySpawnPacket;
import de.jpx3.intave.packet.contract.immutable.Rotated;
import de.jpx3.intave.registry.PacketTypeRegistries;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.share.Rotation;
import io.netty.buffer.ByteBuf;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.packet.wire.WirePacketTestSupport.roundTrip;
import static org.junit.jupiter.api.Assertions.*;

final class EntitySpawnWirePacketTest {
  @Test
  void readsEveryRegisteredSpawnLayoutAndPreservesTheRestOfThePacket() {
    for (int protocol : PacketTypeRegistries.clientbound().supportedProtocolVersions()) {
      for (Server kind : new Server[]{SPAWN_ENTITY, SPAWN_ENTITY_LIVING, NAMED_ENTITY_SPAWN}) {
        if (PacketTypeRegistries.clientbound().idOf(PLAY, kind, protocol) < 0) continue;
        int typeId = protocol < 393 ? (kind == SPAWN_ENTITY_LIVING ? 54 : 1) : 1;
        EntitySpawnData packet = spawn(protocol, kind, typeId, false);
        assertEquals(300, packet.entityId());
        if (packet instanceof NamedEntitySpawnPacket named) {
          assertEquals(protocol == 5 ? "Alex" : null, named.profileName());
          if (protocol <= 47) {
            var spawn = assertInstanceOf(NamedEntitySpawnWirePacket.WithHeldItem.class, named);
            assertEquals("dirt", spawn.initialHeldItem(protocol).type().path());
          }
        }
        assertEquals(protocol <= 47 && kind != NAMED_ENTITY_SPAWN ? null : new UUID(91, -16), packet.entityUuid());
        assertEquals(-0.5, packet.position().getX());
        assertEquals(64.25, packet.position().getY());
        assertEquals(-3, packet.position().getZ());
        Rotation rotation = assertInstanceOf(Rotated.class, packet).rotation();
        assertEquals(kind == SPAWN_ENTITY ? new Rotation(90, -45) : new Rotation(-45, 90), rotation, kind + " on " + protocol);
        assertNotNull(packet.typeData(), "Missing type for " + kind + " on " + protocol);
      }
    }
  }

  @Test
  void readsMountVelocityOnBothSidesOfTheSpawnLayoutChange() {
    for (int protocol = 768; protocol <= 779; protocol++) {
      var packet = spawn(protocol, SPAWN_ENTITY, 1, false);
      var motion = assertInstanceOf(EntitySpawnWirePacket.WithSpawnMotion.class, packet).spawnMotion();
      if (protocol < 773) {
        assertEquals(-9 / 8000.0, motion.x());
        assertEquals(7 / 8000.0, motion.y());
        assertEquals(3 / 8000.0, motion.z());
      } else {
        assertEquals(5.0, motion.x(), 0.001);
        assertEquals(0.0, motion.y(), 0.001);
        assertEquals(-1.0, motion.z(), 0.001);
      }
    }
  }

  @Test
  void readsInlinePlayerMetadataAfterRotationAndTheLegacyHeldItem() {
    for (int protocol : new int[]{47, 107, 477}) {
      EntitySpawnData packet = roundTrip(CLIENTBOUND, NAMED_ENTITY_SPAWN, protocol, out -> {
        VARINT.encode(out, 5);
        out.writeZero(16 + (protocol == 47 ? 12 : 24));
        out.writeShort(0x1234);
        if (protocol == 47) out.writeShort(52);
        out.writeByte(0);
        if (protocol != 47) VARINT.encode(out, 0);
        out.writeByte(8).writeByte(protocol == 47 ? 127 : 255);
      });
      var fields = new TreeMap<Integer, String>();
      ((EntityMetadataEntries) packet).collectMetadata(protocol, packet.typeData(), (index, value) -> fields.put(index, value.get()));
      assertEquals(Map.of(0, "flags (byte) = 8 [sprinting]"), fields);
    }
  }

  @Test
  void resolvesTheWireTypeInTheReceivingClientsRegistry() {
    var tnt = spawn(47, SPAWN_ENTITY, 50, false);
    var creeper = spawn(47, SPAWN_ENTITY_LIVING, 50, false);
    assertFalse(tnt.typeData().isLivingEntity());
    assertEquals("creeper", creeper.entityType().path());
    assertTrue(creeper.typeData().isLivingEntity());
    var babyZombie = spawn(47, SPAWN_ENTITY_LIVING, 54, true);
    assertTrue(babyZombie.initiallySmall(47));
    assertEquals(1.95F, babyZombie.typeData().size().height());
    assertFalse(spawn(47, SPAWN_ENTITY_LIVING, 54, false).initiallySmall(47));
    for (int[] entry : new int[][]{{735, 101}, {751, 102}, {759, 112}, {761, 113}, {762, 118}, {777, 154}}) {
      int protocol = entry[0];
      var zombie = spawn(protocol, protocol < 759 ? SPAWN_ENTITY_LIVING : SPAWN_ENTITY, entry[1], false);
      assertEquals("zombie", zombie.entityType().path());
      assertTrue(zombie.typeData().isLivingEntity());
    }
    assertEquals("polar_bear", spawn(210, SPAWN_ENTITY_LIVING, 102, false).entityType().path());
    assertTrue(spawn(777, SPAWN_ENTITY, 133, false).typeData().isLivingEntity());
    assertFalse(spawn(777, SPAWN_ENTITY, 33, false).typeData().isLivingEntity());
    assertNull(spawn(777, SPAWN_ENTITY, Integer.MAX_VALUE, false).typeData());
  }

  private EntitySpawnData spawn(int protocol, Server kind, int typeId, boolean baby) {
    return roundTrip(CLIENTBOUND, kind, protocol, out -> {
      VARINT.encode(out, 300);
      if (protocol == 5 && kind == NAMED_ENTITY_SPAWN) {
        VARINT_STRING.encode(out, new UUID(91, -16).toString());
        VARINT_STRING.encode(out, "Alex");
        VARINT.encode(out, 1);
        VARINT_STRING.encode(out, "textures");
        VARINT_STRING.encode(out, "value");
        VARINT_STRING.encode(out, "signature");
      } else if (protocol >= 107 || protocol == 47 && kind == NAMED_ENTITY_SPAWN) {
        out.writeLong(91).writeLong(-16);
      }
      if (kind != NAMED_ENTITY_SPAWN) {
        if (protocol < (kind == SPAWN_ENTITY ? 477 : 315)) out.writeByte(typeId);
        else VARINT.encode(out, typeId);
      }
      if (protocol <= 47) out.writeInt(-16).writeInt(2056).writeInt(-96);
      else out.writeDouble(-0.5).writeDouble(64.25).writeDouble(-3);
      writeRemaining(out, protocol, kind, baby);
    });
  }

  private void writeRemaining(ByteBuf out, int protocol, Server kind, boolean baby) {
    if (kind == NAMED_ENTITY_SPAWN || kind == SPAWN_ENTITY_LIVING) {
      out.writeByte(-32).writeByte(64);
      if (kind == SPAWN_ENTITY_LIVING) out.writeByte(7).writeInt(100).writeShort(-12);
      else if (protocol <= 47) out.writeShort(3);
      if (baby) out.writeByte(12).writeByte(1);
      if (protocol < 573) out.writeByte(protocol <= 47 ? 127 : 255);
    } else if (protocol < 759) {
      out.writeByte(-32).writeByte(64).writeInt(1).writeShort(-9).writeShort(7).writeShort(3);
    } else {
      if (protocol >= 773) RawVector3d.LOW_PRECISION_STREAM_CODEC.encode(out, new RawVector3d(5, 0, -1));
      out.writeByte(-32).writeByte(64).writeByte(7);
      VARINT.encode(out, 253);
      if (protocol < 773) out.writeShort(-9).writeShort(7).writeShort(3);
    }
  }
}

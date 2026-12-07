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

package de.jpx3.intave.module.debug;

import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.immutable.EntityMetadataPacket;
import de.jpx3.intave.packet.contract.immutable.EntityPositionPacket;
import de.jpx3.intave.packet.contract.immutable.EntitySpawnPacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Position;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static org.junit.jupiter.api.Assertions.*;

class DebugWireframeTest {
  @Test
  void collisionTransformsAreRelativeToSpawnEvenAfterMultipleUpdatesAtLargeWorldCoordinates() {
    DebugWireframe frame = new DebugWireframe(-1000, true);
    List<Packet> packets = new ArrayList<>();
    double x = 20_000_000;
    BoundingBox box = new BoundingBox(x, 63, 0, x + 1, 64, 1);
    frame.update(777, 1, box, packets::add);
    frame.update(777, 1, box.offset(1, 0, 0), packets::add);
    packets.clear();
    frame.update(777, 1, new BoundingBox(x + 1.25, 63, 0, x + 2, 64, 1), packets::add);

    var firstEdge = packets.get(0);
    assertEquals(ENTITY_METADATA, firstEdge.type());
    var buf = Unpooled.buffer();
    try {
      WirePackets.encodePacket(PLAY, firstEdge, 777, buf);
      VARINT.decode(buf);
      assertEquals(-1000, VARINT.decode(buf));
      assertEquals(11, buf.readUnsignedByte());
      VARINT.decode(buf);
      assertEquals(1.25f, buf.readFloat());
      assertEquals(0f, buf.readFloat());
      assertEquals(0f, buf.readFloat());
      assertEquals(12, buf.readUnsignedByte());
      VARINT.decode(buf);
      assertEquals(0.75f + 1f / 64, buf.readFloat());
    } finally {
      buf.release();
    }
  }

  @Test
  void reusesEveryEdgeAndOnlyResizesTheFourVerticalEdgesWhenCrouching() {
    DebugWireframe frame = new DebugWireframe(-1000, false);
    List<Packet> packets = new ArrayList<>();
    BoundingBox box = new BoundingBox(2, 5, 9, 3, 7, 12);
    frame.update(777, 1, box, packets::add);
    assertEquals(24, packets.size());
    Map<Integer, Position> origins = new HashMap<>();
    for (int i = 0; i < packets.size(); i += 2) {
      assertEquals(SPAWN_ENTITY, packets.get(i).type());
      EntitySpawnPacket spawn = (EntitySpawnPacket) packets.get(i);
      assertNull(origins.put(spawn.entityId(), spawn.position()));
      assertEquals(ENTITY_METADATA, packets.get(i + 1).type());
      assertEquals(spawn.entityId(), ((EntityMetadataPacket) packets.get(i + 1)).entityId());
    }
    assertEquals(frame.entityIds().boxed().collect(Collectors.toSet()), origins.keySet());
    packets.clear();
    frame.update(777, 1, box.offset(0, 0, 0), packets::add);
    assertTrue(packets.isEmpty());
    BoundingBox moved = box.offset(-3, 0.5, 1);
    frame.update(777, 1, moved, packets::add);
    assertEquals(12, packets.size());
    assertTrue(packets.stream().allMatch(packet -> packet.type() == ENTITY_TELEPORT));
    for (var entry : packets) {
      var move = (EntityPositionPacket) entry;
      assertEquals(origins.get(move.entityId()).add(-3, 0.5, 1), move.position());
    }
    packets.clear();
    frame.update(777, 1, new BoundingBox(moved.minX, moved.minY, moved.minZ, moved.maxX, moved.maxY - 0.5, moved.maxZ), packets::add);
    assertEquals(8, packets.size());
    assertEquals(4, packets.stream().filter(packet -> packet.type() == ENTITY_METADATA).count());
    assertEquals(4, packets.stream().filter(packet -> packet.type() == ENTITY_TELEPORT).count());
  }
}

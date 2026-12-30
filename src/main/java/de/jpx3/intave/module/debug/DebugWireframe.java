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
import de.jpx3.intave.packet.wire.entity.EntityMetadataWirePacket;
import de.jpx3.intave.packet.wire.entity.EntityPositionWirePacket;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Position;

import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.IntStream;

final class DebugWireframe {
  static final int EDGE_COUNT = 12;
  private final float thickness;

  private final int firstId;
  private final Position[] origins = new Position[EDGE_COUNT];
  private final Position[] collisionAnchors;
  private BoundingBox previous;
  private int previousStateId;
  private Position sharedAnchor;

  DebugWireframe(int firstId, boolean collision) {
    this(firstId, collision, 1f / 64);
  }

  DebugWireframe(int firstId, boolean collision, float thickness) {
    this.firstId = firstId;
    this.thickness = thickness;
    this.collisionAnchors = collision ? new Position[EDGE_COUNT] : null;
  }

  boolean canDisplayCollisionAt(BoundingBox box) {
    // Keep the actual client entities within a chunk's distance of the outline for ticking and culling.
    return collisionAnchors[0].distanceSquared(box.minX, box.minY, box.minZ) < 16 * 16;
  }

  IntStream entityIds() {
    return IntStream.range(firstId, firstId + EDGE_COUNT);
  }

  /** Keep long edges in render range by positioning the entities together and drawing in local coordinates. */
  void updateAt(int protocol, int stateId, Position anchor, BoundingBox localBox, Consumer<Packet> send) {
    if (sharedAnchor != null && !sharedAnchor.equals(anchor)) {
      entityIds().forEach(id -> send.accept(EntityPositionWirePacket.teleport(protocol, id, anchor)));
    }
    sharedAnchor = anchor;
    update(protocol, stateId, localBox, send);
  }

  void update(int protocol, int stateId, BoundingBox box, Consumer<Packet> send) {
    if (box.equals(previous) && stateId == previousStateId) {
      return;
    }
    float width = extent(box.maxX, box.minX), height = extent(box.maxY, box.minY), depth = extent(box.maxZ, box.minZ);
    boolean resizeX = previous == null || width != extent(previous.maxX, previous.minX);
    boolean resizeY = previous == null || height != extent(previous.maxY, previous.minY);
    boolean resizeZ = previous == null || depth != extent(previous.maxZ, previous.minZ);
    int index = 0;
    for (int a = 0; a < 2; a++) {
      for (int b = 0; b < 2; b++) {
        double x = a == 0 ? box.minX : box.maxX;
        double y = b == 0 ? box.minY : box.maxY;
        double z = b == 0 ? box.minZ : box.maxZ;
        edge(send, protocol, stateId, index++, box.minX, a == 0 ? box.minY : box.maxY, z, width, thickness, thickness, resizeX);
        edge(send, protocol, stateId, index++, x, box.minY, z, thickness, height, thickness, resizeY);
        edge(send, protocol, stateId, index++, x, y, box.minZ, thickness, thickness, depth, resizeZ);
      }
    }
    previous = box;
    previousStateId = stateId;
  }

  private float extent(double max, double min) {
    return (float) (max - min) + thickness;
  }

  private void edge(Consumer<Packet> send, int protocol, int stateId, int index, double x, double y, double z,
                    float scaleX, float scaleY, float scaleZ, boolean resize) {
    // Center the rod on the mathematical edge, including where two collision boxes meet.
    Position origin = Position.of(x - thickness / 2, y - thickness / 2, z - thickness / 2);
    int id = firstId + index;
    boolean moved = !origin.equals(origins[index]);
    boolean recolor = stateId != previousStateId;
    if (!moved && !resize && !recolor) {
      return;
    }
    if (sharedAnchor != null) {
      if (previous == null) {
        send.accept(EntitySpawnWirePacket.blockDisplay(protocol, id, UUID.randomUUID(), sharedAnchor));
      }
      send.accept(EntityMetadataWirePacket.orientedBlockDisplay(protocol, id, stateId, origin.toNativeVec(),
        scaleX, scaleY, scaleZ, 0, 0, 0, 1));
    } else if (previous == null) {
      send.accept(EntitySpawnWirePacket.blockDisplay(protocol, id, UUID.randomUUID(), origin));
      send.accept(EntityMetadataWirePacket.blockDisplay(protocol, id, stateId, scaleX, scaleY, scaleZ));
      if (collisionAnchors != null) {
        collisionAnchors[index] = origin;
      }
    } else if (collisionAnchors != null) {
      if (recolor) {
        send.accept(EntityMetadataWirePacket.blockDisplay(protocol, id, stateId, scaleX, scaleY, scaleZ));
        if (!moved) {
          return;
        }
      }
      // The client applies translation and scale in the same display transform on its next tick.
      Position anchor = collisionAnchors[index];
      send.accept(EntityMetadataWirePacket.blockDisplayTransform(protocol, id,
        (float) (origin.getX() - anchor.getX()), (float) (origin.getY() - anchor.getY()), (float) (origin.getZ() - anchor.getZ()),
        scaleX, scaleY, scaleZ));
    } else {
      if (moved) {
        send.accept(EntityPositionWirePacket.teleport(protocol, id, origin));
      }
      if (resize || recolor) {
        send.accept(EntityMetadataWirePacket.blockDisplay(protocol, id, stateId, scaleX, scaleY, scaleZ));
      }
    }
    origins[index] = origin;
  }
}

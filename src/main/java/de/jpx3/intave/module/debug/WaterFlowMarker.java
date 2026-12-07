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

import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.wire.entity.EntityMetadataWirePacket;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.Particles;

import java.util.UUID;
import java.util.function.IntConsumer;
import java.util.stream.IntStream;

final class WaterFlowMarker {
  static final int MAX_PARTS = 3;
  private final int firstId;
  private final Position anchor;
  private float height;
  private Motion flow;
  private int parts;

  WaterFlowMarker(BlockPosition block, int firstId) {
    this.anchor = Position.of(block.x() + 0.5, block.y(), block.z() + 0.5);
    this.firstId = firstId;
  }

  IntStream entityIds() {
    return firstId == 0 ? IntStream.empty() : IntStream.range(firstId, firstId + parts);
  }

  void update(User user, int stateId, float height, Motion flow, IntConsumer retire) {
    if (firstId != 0 && this.height == height && flow.equals(this.flow)) return;
    this.height = height;
    this.flow = flow;
    RawVector3d surface = new RawVector3d(0, height + 0.035, 0);
    int nextParts;
    if (flow.lengthSquared() == 0) {
      stroke(user, stateId, 0, surface.add(0, -0.035, 0), surface.add(0, 0.035, 0), 0.07f);
      nextParts = 1;
    } else {
      RawVector3d direction = flow.toRawVector3d();
      RawVector3d side = direction.crossProduct(RawVector3d.Y_AXIS);
      side = side.lengthSqr() < 1E-8 ? RawVector3d.X_AXIS : side.normalize();
      // Start falling arrows at the water height and point into the block.
      RawVector3d center = surface.add(0, -Math.abs(direction.y()) * 0.3, 0);
      RawVector3d tip = center.add(direction.scale(0.3));
      RawVector3d headBase = tip.subtract(direction.scale(0.18));
      stroke(user, stateId, 0, center.subtract(direction.scale(0.3)), tip, 0.035f);
      stroke(user, stateId, 1, headBase.add(side.scale(0.12)), tip, 0.035f);
      stroke(user, stateId, 2, headBase.subtract(side.scale(0.12)), tip, 0.035f);
      nextParts = MAX_PARTS;
    }
    if (firstId != 0) {
      for (int i = nextParts; i < parts; i++) retire.accept(firstId + i);
    }
    parts = nextParts;
  }

  private void stroke(User user, int stateId, int index, RawVector3d from, RawVector3d to, float width) {
    RawVector3d delta = to.subtract(from);
    double length = delta.length();
    if (firstId == 0) {
      int steps = (int) Math.ceil(length / 0.12);
      for (int i = 0; i <= steps; i++) {
        Particles.spawnVillagerHappyParticleAt(user, anchor.add(from.add(delta.scale((double) i / steps))));
      }
      return;
    }
    int id = firstId + index;
    int protocol = user.protocolVersion();
    if (index >= parts) {
      PacketSender.sendSilently(user, EntitySpawnWirePacket.blockDisplay(protocol, id, UUID.randomUUID(), anchor));
    }
    // Both ends of a rod are equivalent. Rotating +Y toward the higher end also handles straight-down arrows.
    RawVector3d base = delta.y() < 0 ? to : from;
    RawVector3d axis = delta.scale((delta.y() < 0 ? -1 : 1) / length);
    double divisor = Math.sqrt(2 * (1 + axis.y()));
    RawVector3d q = RawVector3d.Y_AXIS.crossProduct(axis).scale(1 / divisor);
    double qw = divisor / 2;
    // Block models begin at a corner. Rotate the cross-section's center with the rod before positioning it.
    RawVector3d half = new RawVector3d(width / 2, 0, width / 2);
    RawVector3d twiceCross = q.crossProduct(half).scale(2);
    RawVector3d translation = base.subtract(half.add(twiceCross.scale(qw)).add(q.crossProduct(twiceCross)));
    PacketSender.sendSilently(user, EntityMetadataWirePacket.orientedBlockDisplay(protocol, id, stateId, translation,
      width, (float) length, width, (float) q.x(), (float) q.y(), (float) q.z(), (float) qw));
  }
}

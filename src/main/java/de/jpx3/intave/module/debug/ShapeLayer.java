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

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.user.User;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

final class ShapeLayer implements DebugOverlay {
  private final Material material;
  private final float thickness;
  private final List<DebugWireframe> frames = new ArrayList<>();

  ShapeLayer(Material material, float thickness) {
    this.material = material;
    this.thickness = thickness;
  }

  @Override
  public IntStream entityIds() {
    return frames.stream().flatMapToInt(DebugWireframe::entityIds);
  }

  void clear() {
    frames.clear();
  }

  void update(User user, Set<BoundingBox> boxes, IntUnaryOperator allocate, IntStream.Builder retired) {
    while (frames.size() > boxes.size()) {
      frames.remove(frames.size() - 1).entityIds().forEach(retired);
    }
    if (boxes.isEmpty()) {
      return;
    }
    int protocol = user.protocolVersion();
    int stateId = Blocks.forProtocol(protocol).defaultStateId(material);
    int index = 0;
    for (BoundingBox box : boxes) {
      DebugWireframe frame = index < frames.size() ? frames.get(index) : null;
      if (frame == null || !frame.canDisplayCollisionAt(box)) {
        DebugWireframe next = new DebugWireframe(allocate.applyAsInt(DebugWireframe.EDGE_COUNT), true, thickness);
        if (frame == null) {
          frames.add(next);
        } else {
          frames.set(index, next).entityIds().forEach(retired);
        }
        frame = next;
      }
      frame.update(protocol, stateId, box, packet -> PacketSender.sendSilently(user, packet));
      index++;
    }
  }
}

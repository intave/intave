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
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.user.User;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

final class WireframeOverlay implements DebugOverlay {
  private final Map<Object, DebugWireframe> current = new HashMap<>();
  private final boolean collisions;

  WireframeOverlay(boolean collisions) {
    this.collisions = collisions;
  }

  @Override
  public IntStream entityIds() {
    return current.values().stream().flatMapToInt(DebugWireframe::entityIds);
  }

  void update(User user, int stateId, Map<?, BoundingBox> boxes, IntUnaryOperator allocate, Consumer<int[]> destroy) {
    List<DebugWireframe> retired = new ArrayList<>();
    current.entrySet().removeIf(entry -> {
      if (boxes.containsKey(entry.getKey())) return false;
      retired.add(entry.getValue());
      return true;
    });
    if (collisions && !retired.isEmpty()) {
      for (Map.Entry<?, BoundingBox> box : boxes.entrySet()) {
        if (current.containsKey(box.getKey())) continue;
        Iterator<DebugWireframe> candidates = retired.iterator();
        while (candidates.hasNext()) {
          DebugWireframe frame = candidates.next();
          if (frame.canDisplayCollisionAt(box.getValue())) {
            current.put(box.getKey(), frame);
            candidates.remove();
            break;
          }
        }
        if (retired.isEmpty()) break;
      }
    }
    if (!retired.isEmpty()) destroy.accept(retired.stream().flatMapToInt(DebugWireframe::entityIds).toArray());
    boxes.forEach((key, box) -> {
      DebugWireframe frame = current.computeIfAbsent(key, unused -> new DebugWireframe(allocate.applyAsInt(DebugWireframe.EDGE_COUNT), collisions));
      frame.update(user.protocolVersion(), stateId, box, packet -> PacketSender.sendSilently(user, packet));
    });
  }
}

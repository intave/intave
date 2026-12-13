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

package de.jpx3.intave.module.tracker.entity;

import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/** Piston heads currently moving in one observer's world, in acknowledgement order. */
public final class EntityPistonTracker {
  private final Map<BlockPosition, Head> heads = new HashMap<>();

  public void start(BlockPosition base, Direction facing, boolean extending, boolean sticky, boolean legacy) {
    // On 1.8 a retracting base can only move something in the head cell if it pulls a block.
    if (legacy && !extending && !sticky) {
      heads.remove(base);
      return;
    }
    heads.put(base, new Head(base.offset(facing), facing, extending, legacy));
  }

  public void tick(Collection<Entity> entities) {
    if (heads.isEmpty()) return;
    heads.values().removeIf(head -> head.finishedAfterTick(entities));
  }

  public void reset(Collection<Entity> entities) {
    heads.clear();
    for (Entity entity : entities) entity.clearPistonContact();
  }

  private static final class Head {
    private final BoundingBox[] areas;
    private int step;

    Head(BlockPosition head, Direction facing, boolean extending, boolean legacy) {
      int x = head.getX(), y = head.getY(), z = head.getZ();
      BoundingBox cell = new BoundingBox(x, y, z, x + 1, y + 1, z + 1);
      // 1.8 performs one final collision pass after both half-block steps.
      // During retraction that is the only pass that can push an entity.
      if (!extending) {
        areas = legacy ? new BoundingBox[]{null, null, cell} : new BoundingBox[]{cell, cell};
        return;
      }
      int dx = facing.normalX(), dy = facing.normalY(), dz = facing.normalZ();
      BoundingBox firstHalf = new BoundingBox(
        x - Math.min(dx, 0) * 0.5, y - Math.min(dy, 0) * 0.5, z - Math.min(dz, 0) * 0.5,
        x + 1 - Math.max(dx, 0) * 0.5, y + 1 - Math.max(dy, 0) * 0.5, z + 1 - Math.max(dz, 0) * 0.5
      );
      areas = legacy ? new BoundingBox[]{firstHalf, cell, cell} : new BoundingBox[]{firstHalf, cell};
    }

    boolean finishedAfterTick(Collection<Entity> entities) {
      BoundingBox area = areas[step++];
      if (area != null) {
        for (Entity entity : entities) entity.checkPistonContact(area);
      }
      return step == areas.length;
    }
  }
}

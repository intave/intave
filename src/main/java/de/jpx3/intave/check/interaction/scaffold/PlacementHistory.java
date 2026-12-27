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

package de.jpx3.intave.check.interaction.scaffold;

import de.jpx3.intave.gc.GarbageCollector;
import de.jpx3.intave.share.BlockPosition;

import java.util.ArrayList;
import java.util.List;

final class PlacementHistory {
  private final List<BlockPosition> blocks = GarbageCollector.watch(new ArrayList<>());
  private final int limit;

  PlacementHistory(int limit) {
    this.limit = limit;
  }

  void add(BlockPosition block) {
    if (blocks.size() >= limit) {
      blocks.remove(0);
    }
    blocks.add(block);
  }

  void clear() {
    blocks.clear();
  }

  boolean isStraight(int allowedHeightChanges) {
    BlockPosition previous = null;
    boolean lockedOnX = false;
    boolean lockedOnZ = false;
    int heightChanges = 0;
    for (BlockPosition block : blocks) {
      if (previous != null) {
        if (previous.getY() != block.getY()) {
          heightChanges++;
          if (heightChanges > allowedHeightChanges) {
            return false;
          }
        } else {
          boolean sameX = previous.getX() == block.getX();
          boolean sameZ = previous.getZ() == block.getZ();
          if ((lockedOnX && !sameX) || (lockedOnZ && !sameZ)) {
            return false;
          }
          lockedOnX |= sameX;
          lockedOnZ |= sameZ;
        }
      }
      previous = block;
    }
    return lockedOnX || lockedOnZ;
  }
}

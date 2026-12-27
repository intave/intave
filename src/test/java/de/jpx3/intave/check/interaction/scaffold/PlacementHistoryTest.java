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

import de.jpx3.intave.share.BlockPosition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlacementHistoryTest {
  @Test
  void sneakRequiresLevelPlacementsAndSpeedAllowsTwoHeightChanges() {
    PlacementHistory history = new PlacementHistory(5);
    history.add(new BlockPosition(-3, 64, 1));
    history.add(new BlockPosition(-2, 64, 1));
    assertTrue(history.isStraight(0));

    history.add(new BlockPosition(-1, 65, 1));
    history.add(new BlockPosition(0, 64, 1));
    assertFalse(history.isStraight(0));
    assertTrue(history.isStraight(2));

    history.add(new BlockPosition(1, 65, 1));
    assertFalse(history.isStraight(2));
  }

  @Test
  void aTurnStopsCountingOnceItLeavesTheHistory() {
    PlacementHistory history = new PlacementHistory(3);
    history.add(new BlockPosition(0, 64, 0));
    history.add(new BlockPosition(1, 64, 0));
    history.add(new BlockPosition(1, 64, 1));
    assertFalse(history.isStraight(0));

    history.add(new BlockPosition(1, 64, 2));
    assertTrue(history.isStraight(0));
    history.clear();
    assertFalse(history.isStraight(0));
  }
}

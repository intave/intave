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

package de.jpx3.intave.block.variant.index;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class IndexerTest {
  @Test
  void onlyTheNativeDefaultGetsZeroRegardlessOfEnumerationOrder() {
    var states = List.of("north_wet", "north_dry", "east_wet", "east_dry");
    for (String defaultState : states) {
      var index = Indexer.indexStates(defaultState, states);
      assertEquals(Set.copyOf(states), index.keySet());
      assertEquals(states.size(), new HashSet<>(index.values()).size());
      assertEquals(0, index.get(defaultState));
      for (String state : states) {
        if (!state.equals(defaultState)) {
          assertTrue(index.get(state) > 0);
        }
      }
    }
  }
}

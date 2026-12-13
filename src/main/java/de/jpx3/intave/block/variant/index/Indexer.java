package de.jpx3.intave.block.variant.index;

import org.bukkit.Material;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

interface Indexer {
  Map<Object, Integer> index(Material type);

  static Map<Object, Integer> indexStates(Object defaultState, Iterable<?> states) {
    Map<Object, Integer> index = new HashMap<>();
    index.put(defaultState, 0);

    // Keep non-default IDs opaque so callers cannot interpret them as legacy metadata.
    Set<Integer> takenIds = new HashSet<>();
    for (Object state : states) {
      if (defaultState.equals(state)) {
        continue;
      }
      int id;
      do {
        id = ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE);
      } while (!takenIds.add(id));
      index.put(state, id);
    }
    return index;
  }
}

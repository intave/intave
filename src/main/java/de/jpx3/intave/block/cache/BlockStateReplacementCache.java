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

package de.jpx3.intave.block.cache;

import de.jpx3.intave.share.BlockCacheEntry;
import de.jpx3.intave.share.BlockPosition;
import it.unimi.dsi.fastutil.longs.Long2ReferenceMap;
import it.unimi.dsi.fastutil.longs.Long2ReferenceMaps;
import it.unimi.dsi.fastutil.longs.Long2ReferenceOpenHashMap;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.ToLongFunction;

final class BlockStateReplacementCache {
  private final Map<BlockPosition, BlockCacheEntry> located = new ConcurrentHashMap<>(96);
  private final Map<BlockPosition, Long> locked = new ConcurrentHashMap<>(96);
  private final Long2ReferenceMap<BlockCacheEntry> indexed = Long2ReferenceMaps.synchronize(new Long2ReferenceOpenHashMap<>(96));

  private final ToLongFunction<BlockPosition> keyer;

  BlockStateReplacementCache(ToLongFunction<BlockPosition> keyer) {
    this.keyer = keyer;
  }

  public BlockCacheEntry byKey(long index) {
    return indexed.get(index);
  }

  public void insert(BlockPosition position, BlockCacheEntry blockCacheEntry) {
    located.put(position, blockCacheEntry);
    indexed.put(keyer.applyAsLong(position), blockCacheEntry);
  }

  public void lock(BlockPosition position) {
    locked.put(position, System.currentTimeMillis());
  }

  public boolean hasLocks() {
    return !locked.isEmpty();
  }

  public boolean unlock(BlockPosition position) {
    return locked.remove(position) != null;
  }

  private boolean isLocked(BlockPosition position) {
    Long since = locked.get(position);
    return since != null && System.currentTimeMillis() - since < 5000L;
  }

  public boolean remove(long key) {
    return indexed.remove(key) != null;
  }

  public boolean contains(long key) {
    return indexed.containsKey(key);
  }

  public boolean internalRefresh() {
    boolean changed = false;
    for (Map.Entry<BlockPosition, BlockCacheEntry> entry : located.entrySet()) {
      BlockPosition location = entry.getKey();
      if (entry.getValue().expired() && !isLocked(location) && located.remove(location, entry.getValue())) {
        changed |= remove(keyer.applyAsLong(location));
        locked.remove(location);
      }
    }
    long cutoff = System.currentTimeMillis() - 10000L;
    locked.entrySet().removeIf(entry -> entry.getValue() < cutoff);
    return changed;
  }

  public boolean chunkReset(int chunkXMinPos, int chunkXMaxPos, int chunkZMinPos, int chunkZMaxPos) {
    boolean changed = false;
    for (BlockPosition location : located.keySet()) {
      if (location.getX() >= chunkXMinPos && location.getX() < chunkXMaxPos &&
        location.getZ() >= chunkZMinPos && location.getZ() < chunkZMaxPos && !isLocked(location)) {
        located.remove(location);
        changed |= remove(keyer.applyAsLong(location));
        locked.remove(location);
      }
    }
    return changed;
  }

  public boolean hasOverridesInBounds(int chunkXMinPos, int chunkXMaxPos, int chunkZMinPos, int chunkZMaxPos) {
    for (BlockPosition location : located.keySet()) {
      if (location.getX() >= chunkXMinPos && location.getX() < chunkXMaxPos &&
        location.getZ() >= chunkZMinPos && location.getZ() < chunkZMaxPos) {
        return true;
      }
    }
    return false;
  }

  public void clear() {
    locked.clear();
    located.clear();
    indexed.clear();
  }

  public int locatedSize() {
    return located.size();
  }

  public int indexedSize() {
    return indexed.size();
  }
}

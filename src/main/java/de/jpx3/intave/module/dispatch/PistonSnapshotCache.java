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

package de.jpx3.intave.module.dispatch;

import de.jpx3.intave.share.BlockPosition;
import org.bukkit.Material;
import org.bukkit.block.Block;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

final class PistonSnapshotCache {
  private static final long RETENTION_NANOS = TimeUnit.SECONDS.toNanos(2);

  private final Map<Key, Snapshot> snapshots = new ConcurrentHashMap<>();
  private final AtomicLong nextCleanup = new AtomicLong(System.nanoTime());

  void capture(Block piston, List<Block> movedBlocks, boolean extending) {
    long now = System.nanoTime();
    removeExpired(now);

    List<BlockPosition> slimeSources = null;
    for (Block movedBlock : movedBlocks) {
      if (movedBlock.getType() == Material.SLIME_BLOCK) {
        if (slimeSources == null) {
          slimeSources = new ArrayList<>();
        }
        slimeSources.add(new BlockPosition(movedBlock.getX(), movedBlock.getY(), movedBlock.getZ()));
      }
    }

    BlockPosition position = new BlockPosition(piston.getX(), piston.getY(), piston.getZ());
    Key key = new Key(piston.getWorld().getUID(), position, extending);
    if (slimeSources == null) {
      snapshots.remove(key);
    } else {
      snapshots.put(key, new Snapshot(slimeSources, now));
    }
  }

  List<BlockPosition> slimeSources(UUID worldId, BlockPosition pistonPosition, boolean extending) {
    long now = System.nanoTime();
    Snapshot snapshot = snapshots.get(new Key(worldId, pistonPosition, extending));
    if (snapshot == null || snapshot.expired(now)) {
      return Collections.emptyList();
    }
    return snapshot.slimeSources;
  }

  private void removeExpired(long now) {
    long next = nextCleanup.get();
    if (now < next || !nextCleanup.compareAndSet(next, now + RETENTION_NANOS)) {
      return;
    }
    snapshots.forEach((key, snapshot) -> {
      if (snapshot.expired(now)) {
        snapshots.remove(key, snapshot);
      }
    });
  }

  private static final class Key {
    private final UUID worldId;
    private final BlockPosition pistonPosition;
    private final boolean extending;

    private Key(UUID worldId, BlockPosition pistonPosition, boolean extending) {
      this.worldId = worldId;
      this.pistonPosition = pistonPosition;
      this.extending = extending;
    }

    @Override
    public boolean equals(Object object) {
      if (this == object) {
        return true;
      }
      if (!(object instanceof Key)) {
        return false;
      }
      Key other = (Key) object;
      return extending == other.extending
        && worldId.equals(other.worldId)
        && pistonPosition.equals(other.pistonPosition);
    }

    @Override
    public int hashCode() {
      int hash = 31 * worldId.hashCode() + pistonPosition.hashCode();
      return 31 * hash + Boolean.hashCode(extending);
    }
  }

  private static final class Snapshot {
    private final List<BlockPosition> slimeSources;
    private final long capturedAt;

    private Snapshot(List<BlockPosition> slimeSources, long capturedAt) {
      this.slimeSources = Collections.unmodifiableList(slimeSources);
      this.capturedAt = capturedAt;
    }

    private boolean expired(long now) {
      return now - capturedAt > RETENTION_NANOS;
    }
  }
}

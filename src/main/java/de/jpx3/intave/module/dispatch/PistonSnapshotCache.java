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

import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.shape.resolve.ShapeResolver;
import de.jpx3.intave.block.tick.piston.PistonMovement.MovedBlock;
import de.jpx3.intave.block.variant.BlockVariantNativeAccess;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.PistonMoveReaction;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;

final class PistonSnapshotCache {
  private static final long RETENTION_NANOS = TimeUnit.SECONDS.toNanos(2);

  private final Map<Key, Snapshot> snapshots = new ConcurrentHashMap<>();
  private final AtomicLong nextCleanup = new AtomicLong(System.nanoTime());

  private final BiFunction<Block, Material, BlockShape> collisionShape;

  PistonSnapshotCache() {
    this((block, type) -> ShapeResolver.pipelineDrill().collisionShapeOf(
      block.getWorld(), null, type, BlockVariantNativeAccess.variantAccess(block, type),
      block.getX(), block.getY(), block.getZ()
    ));
  }

  PistonSnapshotCache(BiFunction<Block, Material, BlockShape> collisionShape) {
    this.collisionShape = collisionShape;
  }

  // Capture before the server replaces the source blocks. Every recipient can reuse the same data.
  void capture(Block piston, List<Block> movedBlocks, boolean extending) {
    long now = System.nanoTime();
    removeExpired(now);

    Key key = new Key(piston.getWorld().getUID(), position(piston), extending);
    List<MovedBlock> blocks = new ArrayList<>(movedBlocks.size());
    List<BlockPosition> slimeSources = new ArrayList<>();
    for (Block block : movedBlocks) {
      // Bukkit also includes blocks that break in front of the piston.
      if (block.getPistonMoveReaction() == PistonMoveReaction.BREAK) continue;
      BlockPosition source = position(block);
      Material type = block.getType();
      if (type == Material.SLIME_BLOCK) {
        slimeSources.add(source);
        blocks.add(new MovedBlock(source, BlockShapes.originCube().elementaryBoxes(), true, false));
      } else if (type.name().equals("HONEY_BLOCK")) {
        BoundingBox honey = new BoundingBox(0.0625, 0, 0.0625, 0.9375, 0.9375, 0.9375);
        blocks.add(new MovedBlock(source, Collections.singletonList(honey), false, true));
      } else {
        BlockShape shape = collisionShape.apply(block, type);
        blocks.add(new MovedBlock(source, shape.normalized(source).elementaryBoxes(), false, false));
      }
    }

    if (blocks.isEmpty()) {
      snapshots.remove(key);
    } else {
      snapshots.put(key, new Snapshot(blocks, slimeSources, now));
    }
  }

  private BlockPosition position(Block block) {
    return new BlockPosition(block.getX(), block.getY(), block.getZ());
  }

  Snapshot lookup(UUID worldId, BlockPosition pistonPosition, boolean extending) {
    if (worldId == null) return Snapshot.EMPTY;
    Snapshot snapshot = snapshots.get(new Key(worldId, pistonPosition, extending));
    return snapshot == null || snapshot.expired(System.nanoTime()) ? Snapshot.EMPTY : snapshot;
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

  static final class Snapshot {
    static final Snapshot EMPTY = new Snapshot(Collections.emptyList(), Collections.emptyList(), 0);

    final List<MovedBlock> blocks;
    final List<BlockPosition> slimeSources;
    private final long capturedAt;

    private Snapshot(List<MovedBlock> blocks, List<BlockPosition> slimeSources, long capturedAt) {
      this.blocks = Collections.unmodifiableList(blocks);
      this.slimeSources = Collections.unmodifiableList(slimeSources);
      this.capturedAt = capturedAt;
    }

    private boolean expired(long now) {
      return now - capturedAt > RETENTION_NANOS;
    }
  }
}

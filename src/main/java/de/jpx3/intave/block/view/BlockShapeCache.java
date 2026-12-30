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

package de.jpx3.intave.block.view;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.shape.ShapeCacheBehavior;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import java.util.concurrent.atomic.AtomicReferenceArray;

/** One bounded window per packet view. Always look up the packet state before consulting a slot. */
final class BlockShapeCache {
  private static final int SIDE = 8;
  private static final int MASK = SIDE - 1;
  private final AtomicReferenceArray<Entry> slots = new AtomicReferenceArray<>(SIDE * SIDE * SIDE);
  private final User user;

  BlockShapeCache(User user) {
    this.user = user;
  }

  Entry at(BlockState state, int x, int y, int z) {
    int protocol = user.protocolVersion();
    int index = ((y & MASK) * SIDE + (z & MASK)) * SIDE + (x & MASK);
    Entry entry = slots.get(index);
    if (entry == null || !entry.matches(state, x, y, z, protocol)) {
      entry = new Entry(state, x, y, z, protocol);
      slots.set(index, entry);
    }
    return entry;
  }

  // Packet and diagnostic threads can read concurrently. Replacing a slot never changes a reader's key.
  final class Entry {
    private final BlockPosition position;
    private final BlockState state;
    private final int protocol;
    private final ShapeCacheBehavior behavior;
    private final long version;
    private volatile BlockShape outline;
    private volatile BlockShape collision;
    // Publish the local shape last so an identical outline and collision can share the translated object.
    private volatile BlockShape outlineSource;
    private volatile BlockShape collisionSource;
    private volatile BlockShape interaction;
    private volatile ShapePair dynamicShapePair;

    private Entry(BlockState state, int x, int y, int z, int protocol) {
      this.position = new BlockPosition(x, y, z);
      this.state = state;
      this.protocol = protocol;
      this.behavior = state.block().shapeCacheBehavior(protocol);
      this.version = worldVersion();
    }

    private long worldVersion() {
      World.Client world = user.world();
      return behavior == ShapeCacheBehavior.NEIGHBORS ? world.terrainRevision() : world.epoch();
    }

    boolean dynamic() {
      return behavior == ShapeCacheBehavior.DYNAMIC;
    }

    private boolean matches(BlockState state, int x, int y, int z, int protocol) {
      return this.state == state && this.protocol == protocol
        && position.getX() == x && position.getY() == y && position.getZ() == z && version == worldVersion();
    }

    // Re-evaluate the moving entity every time. Reuse the world shape only for the same local shape.
    private BlockShape translateDynamic(BlockShape local) {
      if (local == BlockShapes.emptyShape()) {
        return local;
      }
      ShapePair previous = dynamicShapePair;
      if (previous != null && previous.local == local) {
        return previous.world;
      }
      BlockShape world = local.toWorldSpace(position);
      dynamicShapePair = new ShapePair(local, world);
      return world;
    }

    BlockShape outline() {
      BlockShape shape = outline;
      if (shape == null) {
        BlockShape local = state.outlineShape(user, user.world(), position, user.meta().movement());
        if (dynamic()) {
          return translateDynamic(local);
        }
        shape = local == collisionSource ? collision : local.toWorldSpace(position);
        outline = shape;
        outlineSource = local;
      }
      return shape;
    }

    BlockShape collision(@Nullable SimulationEnvironment environment) {
      BlockShape shape = collision;
      if (shape == null) {
        BlockShape local = environment == null
          ? state.collisionShape(user, user.world(), position)
          : state.collisionShape(user, user.world(), position, environment);
        if (dynamic()) {
          return translateDynamic(local);
        }
        shape = local == outlineSource ? outline : local.toWorldSpace(position);
        collision = shape;
        collisionSource = local;
      }
      return shape;
    }

    BlockShape interaction() {
      BlockShape shape = interaction;
      if (shape == null) {
        BlockShape local = state.interactionShape(user, user.world(), position);
        if (dynamic()) {
          return translateDynamic(local);
        }
        shape = local.toWorldSpace(position);
        interaction = shape;
      }
      return shape;
    }
  }

  private static final class ShapePair {
    private final BlockShape local;
    private final BlockShape world;

    private ShapePair(BlockShape local, BlockShape world) {
      this.local = local;
      this.world = world;
    }
  }
}

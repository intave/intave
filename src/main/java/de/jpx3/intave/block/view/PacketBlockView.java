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
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.ClientChunkState;
import de.jpx3.intave.world.WorldHeight;
import de.jpx3.intave.world.section.Section;
import de.jpx3.intave.world.section.SectionView;

public final class PacketBlockView implements BlockView {
  private final User user;
  private final BlockShapeCache shapes;
  private Region tracked;
  private long revision;
  private int trackedProtocol;
  private boolean dynamicRegion;

  public PacketBlockView(User user) {
    this.user = user;
    this.shapes = new BlockShapeCache(user);
  }

  @Override
  public boolean trackRegion(@Nullable Region previous, Region next) {
    long current = user.world().terrainRevision();
    int protocol = user.protocolVersion();
    boolean unchanged = previous != null && previous == tracked && current == revision
      && protocol == trackedProtocol && !dynamicRegion;
    dynamicRegion = false;
    trackedProtocol = protocol;
    revision = current;
    tracked = next;
    return unchanged;
  }

  @Override
  public WorldHeight.Bounds heightBounds() {
    return user.world().heightBounds();
  }

  @Override
  public Section sectionAt(int x, int y, int z) {
    return user.world().sectionAt(x, y, z);
  }

  @Override
  public SectionView sectionViewAt(int x, int y, int z) {
    return user.world().sectionViewAt(x, y, z);
  }

  @Override
  public boolean isChunkLoaded(int x, int z) {
    return user.world().isChunkLoaded(x, z);
  }

  @Override
  public ClientChunkState chunkLoadState(int x, int z) {
    return user.world().chunkLoadState(x, z);
  }

  @Override
  public @Nullable BlockState knownStateAt(int x, int y, int z) {
    return user.world().knownStateAt(x, y, z);
  }

  @Override
  public BlockState stateAt(int x, int y, int z) {
    return user.world().stateAt(x, y, z);
  }

  @Override
  public BlockShape outlineShapeAt(int x, int y, int z) {
    return outlineShapeAt(stateAt(x, y, z), x, y, z);
  }

  @Override
  public BlockShape outlineShapeAt(BlockState state, int x, int y, int z) {
    if (state.isAir()) {
      return BlockShapes.emptyShape();
    }
    return shapes.at(state, x, y, z).outline();
  }

  @Override
  public BlockShape interactionShapeAt(User viewer, BlockPosition position) {
    if (viewer != user) {
      return BlockView.super.interactionShapeAt(viewer, position);
    }
    BlockState state = stateAt(position);
    if (state.isAir()) {
      return BlockShapes.emptyShape();
    }
    return shapes.at(state, position.getX(), position.getY(), position.getZ()).interaction();
  }

  @Override
  public BlockShape collisionShapeAt(int x, int y, int z) {
    return collisionShapeAt(stateAt(x, y, z), x, y, z);
  }

  @Override
  public BlockShape collisionShapeAt(BlockState state, int x, int y, int z) {
    return collisionShapeAt(null, state, x, y, z);
  }

  @Override
  public BlockShape playerCollisionShapeAt(BlockState state, int x, int y, int z) {
    if (state.isAir()) {
      return BlockShapes.emptyShape();
    }
    BlockShapeCache.Entry entry = shapes.at(state, x, y, z);
    if (entry.dynamic() && tracked != null && tracked.contains(x, y, z)) {
      dynamicRegion = true;
    }
    return entry.collision(user.meta().movement());
  }

  @Override
  public BlockShape collisionShapeAt(@Nullable SimulationEnvironment environment, BlockState state, int x, int y, int z) {
    if (state.isAir()) {
      return BlockShapes.emptyShape();
    }
    return shapes.at(state, x, y, z).collision(environment);
  }

  @Override
  public boolean hasPredictionAt(int x, int y, int z, boolean sequencedOnly) {
    return user.world().hasPredictionAt(x, y, z, sequencedOnly);
  }
}

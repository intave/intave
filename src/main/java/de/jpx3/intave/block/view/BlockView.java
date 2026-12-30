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
import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.ClientMath;
import de.jpx3.intave.share.MutableBlockPosition;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;
import de.jpx3.intave.world.section.Section;
import org.jetbrains.annotations.NotNull;

public interface BlockView extends World {
  BlockView EMPTY = new BlockView() {};

  @Override
  default Section sectionAt(int x, int y, int z) {
    return null;
  }

  /**
   * Start tracking the next region. Return true only if the previous region is still
   * unchanged. Views without change tracking require a full scan.
   */
  default boolean trackRegion(@Nullable Region previous, Region next) {
    return false;
  }

  /** Inclusive block coordinates. A region's identity also identifies its scan. */
  final class Region {
    public final int minX, minY, minZ, maxX, maxY, maxZ;

    public Region(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
      this.minX = minX;
      this.minY = minY;
      this.minZ = minZ;
      this.maxX = maxX;
      this.maxY = maxY;
      this.maxZ = maxZ;
    }

    public boolean contains(int x, int y, int z) {
      return minX <= x && x <= maxX && minY <= y && y <= maxY && minZ <= z && z <= maxZ;
    }

    public boolean matches(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
      return this.minX == minX && this.minY == minY && this.minZ == minZ
        && this.maxX == maxX && this.maxY == maxY && this.maxZ == maxZ;
    }
  }

  default @NotNull BlockShape outlineShapeAt(int x, int y, int z) {
    return collisionShapeAt(x, y, z);
  }

  default BlockShape outlineShapeAt(BlockState state, int x, int y, int z) {
    return outlineShapeAt(x, y, z);
  }

  default BlockShape outlineShapeAt(BlockState state, BlockPosition position) {
    return outlineShapeAt(state, position.getX(), position.getY(), position.getZ());
  }

  default @NotNull BlockShape outlineShapeAt(BlockPosition position) {
    return outlineShapeAt(position.getBlockX(), position.getBlockY(), position.getBlockZ());
  }

  default @NotNull BlockShape interactionShapeAt(User user, BlockPosition position) {
    return stateAt(position).interactionShape(user, this, position).toWorldSpace(position);
  }

  default @NotNull BlockShape collisionShapeAt(int x, int y, int z) {
    return BlockShapes.emptyShape();
  }

  default BlockShape collisionShapeAt(BlockState state, int x, int y, int z) {
    return collisionShapeAt(x, y, z);
  }

  default BlockShape playerCollisionShapeAt(BlockState state, int x, int y, int z) {
    return collisionShapeAt(state, x, y, z);
  }

  default BlockShape playerCollisionShapeAt(BlockState state, BlockPosition position) {
    return playerCollisionShapeAt(state, position.getX(), position.getY(), position.getZ());
  }

  default BlockShape collisionShapeAt(SimulationEnvironment environment, BlockState state, int x, int y, int z) {
    return collisionShapeAt(state, x, y, z);
  }

  default @NotNull BlockShape collisionShapeAt(BlockPosition position) {
    return collisionShapeAt(position.getBlockX(), position.getBlockY(), position.getBlockZ());
  }

  default @NotNull Material typeAt(int posX, int posY, int posZ) {
    return stateAt(posX, posY, posZ).material();
  }

  default @NotNull Material typeAt(BlockPosition position) {
    return typeAt(position.getBlockX(), position.getBlockY(), position.getBlockZ());
  }

  default Material typeAt(Position position) {
    return typeAt(position.getBlockX(), position.getBlockY(), position.getBlockZ());
  }

  default Material typeAt(MutableBlockPosition position) {
    return typeAt(position.x(), position.y(), position.z());
  }

  default Material typeAt(double x, double y, double z) {
    return typeAt(ClientMath.floor(x), ClientMath.floor(y), ClientMath.floor(z));
  }

  default BlockShape collisionShapeAt(MutableBlockPosition position) {
    return collisionShapeAt(position.x(), position.y(), position.z());
  }

  default Fluid fluidAt(MutableBlockPosition position) {
    return fluidAt(position.x(), position.y(), position.z());
  }

  default Fluid fluidAt(double x, double y, double z) {
    return fluidAt(ClientMath.floor(x), ClientMath.floor(y), ClientMath.floor(z));
  }
}

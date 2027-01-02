/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.block.shape.resolve.patch;

import de.jpx3.intave.block.BlockProperties;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;
import org.bukkit.Material;
import org.bukkit.World;

import static de.jpx3.intave.share.Direction.Axis.X_AXIS;
import static de.jpx3.intave.share.Direction.Axis.Y_AXIS;

final class BambooBlockPatch extends BlockShapePatch {
  private static final BlockProperties OFFSETS = BlockProperties.builder()
    .offsetType(BlockProperties.OffsetType.XZ)
    .build();

  @Override
  public BlockShape collisionPatch(World world, User user, int posX, int posY, int posZ, Material type, int blockState, BlockShape shape) {
    return recenter(shape, posX, posZ);
  }

  @Override
  public BlockShape outlinePatch(World world, User user, int posX, int posY, int posZ, Material type, int blockState, BlockShape shape) {
    return recenter(shape, posX, posZ);
  }

  private BlockShape recenter(BlockShape shape, int posX, int posZ) {
    if (shape.isEmpty()) {
      return shape;
    }
    // The variant cache retains the first column's offset. Its native width still reflects the leaves or collision box.
    RawVector3d offset = OFFSETS.offsetAt(posX, posZ);
    double centerX = posX + 0.5 + offset.x();
    double centerZ = posZ + 0.5 + offset.z();
    double radius = (shape.max(X_AXIS) - shape.min(X_AXIS)) * 0.5;
    return BoundingBox.fromBounds(centerX - radius, shape.min(Y_AXIS), centerZ - radius,
      centerX + radius, shape.max(Y_AXIS), centerZ + radius);
  }

  @Override
  public boolean appliesTo(Material material) {
    String name = material.name();
    return "BAMBOO".equals(name) || "BAMBOO_SAPLING".equals(name);
  }
}

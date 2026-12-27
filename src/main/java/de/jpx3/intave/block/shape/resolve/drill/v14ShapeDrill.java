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

package de.jpx3.intave.block.shape.resolve.drill;

import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.variant.BlockVariantRegister;
import de.jpx3.intave.klass.rewrite.PatchyAutoTranslation;
import de.jpx3.intave.klass.rewrite.PatchyTranslateParameters;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.chunk.ChunkProviderServerAccess;
import net.minecraft.server.v1_14_R1.*;
import org.bukkit.Material;
import org.bukkit.World;

@PatchyAutoTranslation
public final class v14ShapeDrill extends AbstractShapeDrill {
  @Override
  @PatchyAutoTranslation
  public BlockShape collisionShapeOf(World world, User user, Material type, int blockState, int posX, int posY, int posZ) {
    IBlockData blockData = (IBlockData) BlockVariantRegister.rawVariantOf(type, blockState);
    IBlockAccess blockAccess = (IBlockAccess) ChunkProviderServerAccess.nativeChunkIfLoaded(world, posX >> 4, posZ >> 4);
    if (blockData == null || blockAccess == null) {
      return BlockShapes.emptyShape();
    }
    VoxelShape collisionShape = blockData.getCollisionShape(blockAccess, blockPositionOf(posX, posY, posZ));
    return shapeFromVoxel(collisionShape, posX, posY, posZ);
  }

  @Override
  @PatchyAutoTranslation
  public BlockShape outlineShapeOf(World world, User user, Material type, int blockState, int posX, int posY, int posZ) {
    IBlockData blockData = (IBlockData) BlockVariantRegister.rawVariantOf(type, blockState);
    IBlockAccess blockAccess = (IBlockAccess) ChunkProviderServerAccess.nativeChunkIfLoaded(world, posX >> 4, posZ >> 4);
    if (blockData == null || blockAccess == null) {
      return BlockShapes.emptyShape();
    }
    VoxelShape voxel = blockData.getShape(blockAccess, blockPositionOf(posX, posY, posZ));
    return shapeFromVoxel(voxel, posX, posY, posZ);
  }

  @PatchyAutoTranslation
  @PatchyTranslateParameters
  private BlockPosition blockPositionOf(int posX, int posY, int posZ) {
    return new BlockPosition(posX, posY, posZ);
  }

  @PatchyAutoTranslation
  @PatchyTranslateParameters
  private BlockShape shapeFromVoxel(VoxelShape voxel, int posX, int posY, int posZ) {
    // should never happen, but just in case
    if (voxel == null) {
      return BlockShapes.emptyShape();
    }
    // check if voxel is static empty
    if (VoxelShapes.a() == voxel) {
      return BlockShapes.emptyShape();
    }
    // check if voxel is static cube
    if (VoxelShapes.b() == voxel) {
      return BlockShapes.cubeAt(posX, posY, posZ);
    }
    // convert complex blocks to native BBs
    return translateWithOffset(voxel.d(), posX, posY, posZ);
  }
}

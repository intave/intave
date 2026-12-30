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
import de.jpx3.intave.block.shape.resolve.drill.acbbs.v8AlwaysCollidingBoundingBox;
import de.jpx3.intave.block.variant.BlockVariantRegister;
import de.jpx3.intave.klass.rewrite.PatchyAutoTranslation;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.user.User;
import net.minecraft.server.v1_8_R3.*;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.craftbukkit.v1_8_R3.CraftWorld;

import java.util.ArrayList;
import java.util.List;

@PatchyAutoTranslation
public final class v8ShapeDrill extends AbstractShapeDrill {
  private static final v8AlwaysCollidingBoundingBox ALWAYS_COLLIDING_BOX = new v8AlwaysCollidingBoundingBox();

  @Override
  @PatchyAutoTranslation
  public BlockShape collisionShapeOf(World world, User user, Material type, int variantIndex, int posX, int posY, int posZ) {
    IBlockData blockData = (IBlockData) BlockVariantRegister.rawVariantOf(type, variantIndex);
    if (blockData == null) {
      return BlockShapes.emptyShape();
    }
    Block block = blockData.getBlock();
    if (block instanceof BlockPiston) {
      return pistonBase(variantIndex, posX, posY, posZ);
    }
    if (block instanceof BlockStepAbstract) {
      return slab(blockData, posX, posY, posZ);
    }
    List<AxisAlignedBB> bbs = new ArrayList<>();
    WorldServer worldServer = ((CraftWorld) world).getHandle();
    BlockPosition blockposition = new BlockPosition(posX, posY, posZ);
    block.updateShape(worldServer, blockposition);
    block.a(worldServer, blockposition, blockData, ALWAYS_COLLIDING_BOX, bbs, null);
    return translate(bbs);
  }

  @Override
  @PatchyAutoTranslation
  public BlockShape outlineShapeOf(World world, User user, Material type, int variantIndex, int posX, int posY, int posZ) {
    IBlockData blockData = (IBlockData) BlockVariantRegister.rawVariantOf(type, variantIndex);
    if (blockData == null) {
      return BlockShapes.emptyShape();
    }
    Block block = blockData.getBlock();
    if (block instanceof BlockPiston) {
      return pistonBase(variantIndex, posX, posY, posZ);
    }
    if (block instanceof BlockStepAbstract) {
      return slab(blockData, posX, posY, posZ);
    }
    if (!block.a(blockData, false)) {
      return BlockShapes.emptyShape();
    }
    WorldServer worldServer = ((CraftWorld) world).getHandle();
    block.updateShape(worldServer, new BlockPosition(posX, posY, posZ));
    return BoundingBox.originFrom(
      block.B(), block.D(), block.F(),
      block.C(), block.E(), block.G()
    ).contextualized(posX, posY, posZ);
  }

  // updateShape reads the live world, which can still be air during a predicted placement.
  private BlockShape slab(IBlockData state, int x, int y, int z) {
    if (!state.a().contains(BlockStepAbstract.HALF)) {
      return BlockShapes.cubeAt(x, y, z);
    }
    double bottom = state.get(BlockStepAbstract.HALF) == BlockStepAbstract.EnumSlabHalf.TOP ? y + 0.5 : y;
    return new BoundingBox(x, bottom, z, x + 1, bottom + 0.5, z + 1);
  }

  // BlockPiston.updateShape reads the live world, which may have advanced past the sent variant.
  private BlockShape pistonBase(int variant, int x, int y, int z) {
    if ((variant & 8) == 0) {
      return BlockShapes.cubeAt(x, y, z);
    }
    Direction facing = Direction.getFront(variant & 7);
    return new BoundingBox(
      x + (facing == Direction.WEST ? 0.25 : 0),
      y + (facing == Direction.DOWN ? 0.25 : 0),
      z + (facing == Direction.NORTH ? 0.25 : 0),
      x + (facing == Direction.EAST ? 0.75 : 1),
      y + (facing == Direction.UP ? 0.75 : 1),
      z + (facing == Direction.SOUTH ? 0.75 : 1)
    );
  }
}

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

package de.jpx3.intave.block.shape.resolve;

import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.shape.ShapeResolverPipeline;
import de.jpx3.intave.diagnostic.ShapeAccessFlowStudy;
import de.jpx3.intave.user.User;
import org.bukkit.Material;
import org.bukkit.World;

import java.util.Set;

final class CubeMemoryPipe implements ShapeResolverPipeline {
  private final ShapeResolverPipeline forward;
  private final CubeMemory collisionCubeMemory = new CubeMemory();
  private final CubeMemory outlineCubeMemory = new CubeMemory();

  public CubeMemoryPipe(ShapeResolverPipeline forward) {
    this.forward = forward;
    this.preloadBlocks();
  }

  public void preloadBlocks() {
    for (Material type : Material.values()) {
      String typeName = type.name();
      // Doubled slabs and retracted pistons can be full cubes for only some states.
      if (typeName.contains("SLAB") || typeName.equals("PISTON") || typeName.equals("STICKY_PISTON")
        || typeName.equals("PISTON_BASE") || typeName.equals("PISTON_STICKY_BASE")) {
        collisionCubeMemory.rememberNonCubic(type);
        outlineCubeMemory.rememberNonCubic(type);
      }
    }
  }

  @Override
  public BlockShape collisionShapeOf(World world, User user, Material type, int variantIndex, int posX, int posY, int posZ) {
    CubeMemory memory = collisionCubeMemory;
    if (memory.knownToBeCubic(type)) {
      ShapeAccessFlowStudy.incremDynamic();
      return BlockShapes.cubeAt(posX, posY, posZ);
    }
    BlockShape shape = forward.collisionShapeOf(world, user, type, variantIndex, posX, posY, posZ);
    if (!memory.knownToBeNonCubic(type) && isInLoadedChunk(world, posX, posZ)) {
      if (shape.isCubic()) {
        forward.downstreamTypeReset(type); // flush downstream type
        memory.rememberCubic(type);
      } else {
        memory.rememberNonCubic(type);
      }
    }
    return shape;
  }

  @Override
  public BlockShape outlineShapeOf(World world, User user, Material type, int variantIndex, int posX, int posY, int posZ) {
    CubeMemory memory = outlineCubeMemory;
    if (memory.knownToBeCubic(type)) {
      ShapeAccessFlowStudy.incremDynamic();
      return BlockShapes.cubeAt(posX, posY, posZ);
    }
    BlockShape shape = forward.outlineShapeOf(world, user, type, variantIndex, posX, posY, posZ);
    if (!memory.knownToBeNonCubic(type) && isInLoadedChunk(world, posX, posZ)) {
      if (shape.isCubic()) {
        forward.downstreamTypeReset(type); // flush downstream type
        memory.rememberCubic(type);
      } else {
        memory.rememberNonCubic(type);
      }
    }
    return shape;
  }

  @Override
  public void downstreamTypeReset(Material type) {
    collisionCubeMemory.reset(type);
    outlineCubeMemory.reset(type);
    forward.downstreamTypeReset(type);
  }

  public static boolean isInLoadedChunk(World world, int x, int z) {
    return world.isChunkLoaded(x >> 4, z >> 4);
  }

  public static class CubeMemory {
    private final Set<Material> cubes = UnsafeCopyOnWriteEnumSet.of(Material.class);
    private final Set<Material> nonCubes = UnsafeCopyOnWriteEnumSet.of(Material.class);

    public void reset(Material type) {
      cubes.remove(type);
      nonCubes.remove(type);
    }

    public void rememberCubic(Material type) {
      cubes.add(type);
      nonCubes.remove(type);
    }

    public void rememberNonCubic(Material type) {
      cubes.remove(type);
      nonCubes.add(type);
    }

    public boolean knownToBeCubic(Material type) {
      return cubes.contains(type);
    }

    public boolean knownToBeNonCubic(Material type) {
      return nonCubes.contains(type);
    }
  }
}

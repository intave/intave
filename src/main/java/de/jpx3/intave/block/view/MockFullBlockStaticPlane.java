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

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import org.jetbrains.annotations.NotNull;

import java.util.BitSet;

public final class MockFullBlockStaticPlane implements BlockView {
  private static final BlockState STONE = Blocks.get(Material.STONE).defaultBlockState();

  private final BitSet filledLayers = new BitSet();
  private final Long2BooleanOpenHashMap blockMap;

  public MockFullBlockStaticPlane() {
    this(16);
  }

  public MockFullBlockStaticPlane(int expectedBlocks) {
    blockMap = new Long2BooleanOpenHashMap(expectedBlocks);
  }

  boolean isStone(int posX, int posY, int posZ) {
    if (posY < -256 || posY >= 256 || posX < -256 || posX >= 256 || posZ < -256 || posZ >= 256) {
      return false;
    }
    return filledLayers.get(posY + 256) || blockMap.get(getKey(posX, posY, posZ));
  }

  public void setStone(int posX, int posY, int posZ) {
    if (posY < -256 || posY >= 256 || posX < -256 || posX >= 256 || posZ < -256 || posZ >= 256) {
      throw new IllegalArgumentException("Invalid position: " + posX + ", " + posY + ", " + posZ);
    }
    blockMap.put(getKey(posX, posY, posZ), true);
  }

  private long getKey(int posX, int posY, int posZ) {
    return ((long) posX & 0xFFFF) | (((long) posY & 0xFFFF) << 16) | (((long) posZ & 0xFFFF) << 32);
  }

  public void horizontalFill(int posY) {
    if (posY < -256 || posY >= 256) {
      throw new IllegalArgumentException("Invalid layer: " + posY);
    }
    filledLayers.set(posY + 256);
  }

  @Override
  public @NotNull BlockShape collisionShapeAt(int posX, int posY, int posZ) {
    return isStone(posX, posY, posZ) ? BlockShapes.cubeAt(posX, posY, posZ) : BlockShapes.emptyShape();
  }

  @Override
  public @NotNull BlockState stateAt(int x, int y, int z) {
    return isStone(x, y, z) ? STONE : Blocks.AIR.defaultBlockState();
  }

  public static MockFullBlockStaticPlane createWithHorizontalPlaneAt(int posY) {
    MockFullBlockStaticPlane plane = new MockFullBlockStaticPlane();
    plane.horizontalFill(posY);
    return plane;
  }
}

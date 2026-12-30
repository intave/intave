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

package de.jpx3.intave.block.shape;

import de.jpx3.intave.share.BoundingBox;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class BlockShapeTest {
  @Test
  void emptyMustBeEmpty() {
    BlockShape empty = BlockShapes.emptyShape();
    assertTrue(empty.isEmpty());
    assertFalse(empty.isCubic());
  }

  @Test
  void testArrayMustBeEmpty() {
    BlockShape empty = BlockShapes.emptyShape();
    ArrayBlockShape array = new ArrayBlockShape(empty);
    assertTrue(array.isEmpty());
  }

  @Test
  void arrayMustNotBeEmptyIfContainsNonEmpty() {
    BlockShape empty = BlockShapes.emptyShape();
    BlockShape nonEmpty = BlockShapes.originCube();
    ArrayBlockShape array = new ArrayBlockShape(empty, nonEmpty);
    assertFalse(array.isEmpty());
  }

  @Test
  void testCubicBoundingBoxMustBeCubic() {
    BlockShape blockShape = BoundingBox.fromLocalBounds(0, 0, 0, 1, 1, 1);
    assertTrue(blockShape.isCubic());
    blockShape = blockShape.toWorldSpace(1, 1, 1);
    assertTrue(blockShape.isCubic());
  }

  @Test
  void testCubeShapeMustBeCubic() {
    BlockShape blockShape = BlockShapes.originCube();
    assertTrue(blockShape.isCubic());
    blockShape = blockShape.toWorldSpace(1, 1, 1);
    assertTrue(blockShape.isCubic());
  }

  @Test
  void testArrayShapeMustBeCubic() {
    BlockShape blockShape = BlockShapes.originCube();
    blockShape.toWorldSpace(1, 1, 1);
    for (int i = 0; i < 10; i++) {
      blockShape = new ArrayBlockShape(blockShape);
    }
    assertTrue(blockShape.isCubic());
  }

  @Test
  void testMergeShapeMustBeCubic() {
    BlockShape blockShape = BlockShapes.originCube();
    blockShape.toWorldSpace(1, 1, 1);
    for (int i = 0; i < 10; i++) {
      blockShape = new MergeBlockShape(blockShape, BlockShapes.emptyShape());
    }
    assertTrue(blockShape.isCubic());
  }

  @Test
  void testMergeShapeMustBeEmpty() {
    BlockShape blockShape = BlockShapes.originCube();
    blockShape.toWorldSpace(1, 1, 1);
    for (int j = 0; j < 10; j++) {
      for (int i = 0; i < j; i++) {
        BlockShape shape = BlockShapes.originCube();
        shape.toWorldSpace(i, i, i);
        blockShape = new MergeBlockShape(blockShape, shape);
      }
      if (j == 0) {
        assertTrue(blockShape.isCubic());
      } else {
        assertFalse(blockShape.isCubic());
      }
    }
  }

  @Test
  void testMerge() {
    BlockShape blockShape = BlockShapes.originCube();
    BlockShape empty = BlockShapes.emptyShape();
    assertSame(blockShape, BlockShapes.merge(blockShape, empty));
    assertSame(blockShape, BlockShapes.merge(blockShape, blockShape));
  }
}

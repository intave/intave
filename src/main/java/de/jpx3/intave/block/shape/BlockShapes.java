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

import de.jpx3.intave.share.Axis;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

public final class BlockShapes {
  private static final BlockShape EMPTY = new EmptyBlockShape();
  private static final BlockShape CUBE = new CubeShape(0,0,0);

  public static BlockShape emptyShape() {
    return EMPTY;
  }

  public static BlockShape originCube() {
    return CUBE;
  }

  public static BlockShape cubeAt(int posX, int posY, int posZ) {
    return new CubeShape(posX, posY, posZ);
  }

  /** Block geometry uses sixteenths of a block, including boxes extending beyond its cell. */
  public static BlockShape box(double x1, double y1, double z1, double x2, double y2, double z2) {
    return BoundingBox.originFromX16(x1, y1, z1, x2, y2, z2);
  }

  public static BlockShape column(double width, double bottom, double top) {
    double inset = (16 - width) / 2;
    return box(inset, bottom, inset, 16 - inset, top, 16 - inset);
  }

  /** Older clients computed both edges independently in single precision. */
  public static BlockShape legacyColumn(float radius, float height) {
    return box(8 - radius, 0, 8 - radius, 8 + radius, height, 8 + radius);
  }

  public static BlockShape height(double height) {
    if (height == 0) {
      return emptyShape();
    }
    return height == 16 ? originCube() : box(0, 0, 0, 16, height, 16);
  }

  public static BlockShape openBox(double bottom, double floor) {
    return merge(
      box(0, bottom, 0, 16, floor, 16),
      box(0, floor, 0, 2, 16, 16), box(14, floor, 0, 16, 16, 16),
      box(2, floor, 0, 14, 16, 2), box(2, floor, 14, 14, 16, 16)
    );
  }

  public static Map<Direction, BlockShape> rotateHorizontal(BlockShape north) {
    Map<Direction, BlockShape> shapes = new EnumMap<>(Direction.class);
    shapes.put(Direction.NORTH, north);
    shapes.put(Direction.EAST, rotateY(north));
    shapes.put(Direction.SOUTH, rotateY(shapes.get(Direction.EAST)));
    shapes.put(Direction.WEST, rotateY(shapes.get(Direction.SOUTH)));
    return shapes;
  }

  public static Map<Direction, BlockShape> rotateAll(BlockShape up) {
    BlockShape north = transform(up, b -> BoundingBox.fromLocalBounds(b.minX, b.minZ, 1 - b.maxY, b.maxX, b.maxZ, 1 - b.minY));
    Map<Direction, BlockShape> shapes = rotateHorizontal(north);
    shapes.put(Direction.UP, up);
    shapes.put(Direction.DOWN, transform(up,
      b -> BoundingBox.fromLocalBounds(b.minX, 1 - b.maxY, 1 - b.maxZ, b.maxX, 1 - b.minY, 1 - b.minZ)));
    return shapes;
  }

  public static Map<Axis, BlockShape> rotateAxis(BlockShape vertical) {
    Map<Axis, BlockShape> shapes = new EnumMap<>(Axis.class);
    shapes.put(Axis.Y_AXIS, vertical);
    shapes.put(Axis.X_AXIS, transform(vertical,
      b -> BoundingBox.fromLocalBounds(b.minY, b.minX, b.minZ, b.maxY, b.maxX, b.maxZ)));
    shapes.put(Axis.Z_AXIS, transform(vertical,
      b -> BoundingBox.fromLocalBounds(b.minX, b.minZ, b.minY, b.maxX, b.maxZ, b.maxY)));
    return shapes;
  }

  private static BlockShape rotateY(BlockShape shape) {
    return transform(shape, b -> BoundingBox.fromLocalBounds(1 - b.maxZ, b.minY, b.minX, 1 - b.minZ, b.maxY, b.maxX));
  }

  private static BlockShape transform(BlockShape shape, Function<BoundingBox, BoundingBox> transform) {
    List<BoundingBox> boxes = new ArrayList<>();
    for (BoundingBox box : shape.elementaryBoxes()) {
      boxes.add(transform.apply(box));
    }
    return fromElementaryBoxes(boxes);
  }

  public static BlockShape merge(@NotNull List<? extends BlockShape> shapes) {
    switch (shapes.size()) {
      case 0:
        return emptyShape();
      case 1:
        return shapes.get(0);
      case 2:
        return shapeFromTwo(shapes.get(0), shapes.get(1));
      default:
        return shapeFromMultiple(shapes);
    }
  }

  public static BlockShape merge(@NotNull BlockShape... shapes) {
    switch (shapes.length) {
      case 0:
        return emptyShape();
      case 1:
        return shapes[0];
      case 2:
        return shapeFromTwo(shapes[0], shapes[1]);
      default:
        return shapeFromMultiple(shapes);
    }
  }

  public static BlockShape optimize(BlockShape input) {
    return optimizedMerge(input.elementaryBoxes());
  }

  public static BlockShape optimizedMerge(@NotNull List<? extends BoundingBox> boxes) {
    switch (boxes.size()) {
      case 0:
        return emptyShape();
      case 1:
        return boxes.get(0);
      default:
        return new ArrayBlockShape(VoxelShape.fromBoxes(boxes).elementaryBoxes());
    }
  }

  /**
   * Reconstructs a shape from its elementary boxes without assuming that every box uses the same
   * coordinate context. This is the canonical inverse of {@link BlockShape#elementaryBoxes()}.
   */
  public static BlockShape fromElementaryBoxes(@NotNull List<? extends BoundingBox> boxes) {
    switch (boxes.size()) {
      case 0:
        return emptyShape();
      case 1:
        return boxes.get(0);
      default:
        return new ArrayBlockShape(boxes);
    }
  }

  public static BlockShape optimizedMerge(@NotNull BoundingBox... boxes) {
    switch (boxes.length) {
      case 0:
        return emptyShape();
      case 1:
        return boxes[0];
      default:
        return new ArrayBlockShape(VoxelShape.fromBoxes(Arrays.asList(boxes)).elementaryBoxes());
    }
  }

  private static BlockShape shapeFromTwo(@NotNull BlockShape first, @NotNull BlockShape second) {
    if (first.isEmpty()) {
      return second;
    }
    if (second.isEmpty() || first == second) {
      return first;
    }
    if (first instanceof VoxelShape) {
      if (second instanceof BoundingBox) {
        return ((VoxelShape) first).combineWith(VoxelShape.fromBox((BoundingBox) second)).optimized();
      } else if (second instanceof VoxelShape) {
        return ((VoxelShape) first).combineWith((VoxelShape) second).optimized();
      }
    }
    return new MergeBlockShape(first, second);
  }

  private static BlockShape shapeFromMultiple(BlockShape... boundingBoxes) {
    return new ArrayBlockShape(boundingBoxes);
  }

  private static BlockShape shapeFromMultiple(@NotNull List<? extends BlockShape> shapes) {
    return new ArrayBlockShape(shapes);
  }
}

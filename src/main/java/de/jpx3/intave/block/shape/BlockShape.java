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

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.JsonStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.share.Axis;
import de.jpx3.intave.share.AxisDirection;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.MovingObjectPosition;
import de.jpx3.intave.share.Position;
import io.netty.buffer.ByteBuf;
import it.unimi.dsi.fastutil.doubles.DoubleSet;

import java.util.ArrayList;
import java.util.List;

public interface BlockShape {
  StreamCodec<ByteBuf, ByteBuf, BlockShape> STREAM_CODEC =
    StreamCodec.dispatchBuilder(BlockShape.class, ByteBufStreamCodecs.UNSIGNED_BYTE)
      .subtype(0, EmptyBlockShape.class, () -> EmptyBlockShape.STREAM_CODEC)
      .subtype(1, CubeShape.class, () -> CubeShape.STREAM_CODEC)
      .subtype(2, BoundingBox.class, () -> BoundingBox.STREAM_CODEC)
      .subtype(3, VoxelShape.class, () -> VoxelShape.STREAM_CODEC)
      .subtype(4, ArrayBlockShape.class, () -> ArrayBlockShape.STREAM_CODEC)
      .subtype(5, MergeBlockShape.class, () -> MergeBlockShape.STREAM_CODEC)
      .subtype(6, ComparisonAlertShape.class, () -> ComparisonAlertShape.STREAM_CODEC)
      .subtype(7, ShiftedBlockShape.class, () -> ShiftedBlockShape.STREAM_CODEC)
      .build();
  StreamCodec<JsonReader, JsonWriter, BlockShape> JSON_CODEC = JsonStreamCodecs.lazy(() ->
    JsonStreamCodecs.listCodecOf(BoundingBox.JSON_CODEC).beforeAndAfter(
      BlockShapes::fromElementaryBoxes,
      BlockShape::elementaryBoxes
    )
  );

  double allowedOffset(Axis axis, BoundingBox entity, double offset);
  double min(Axis axis);
  double max(Axis axis);

  boolean intersectsWith(BoundingBox boundingBox);

  BlockShape toWorldSpace(int posX, int posY, int posZ);

  default BlockShape toWorldSpace(BlockPosition position) {
    return toWorldSpace(position.getBlockX(), position.getBlockY(), position.getBlockZ());
  }

  BlockShape toLocalSpace(int posX, int posY, int posZ);

  default BlockShape toLocalSpace(BlockPosition position) {
    return toLocalSpace(position.getBlockX(), position.getBlockY(), position.getBlockZ());
  }

  void appendUnsortedCoordsTo(Axis axis, DoubleSet appendTo);

  @Nullable
  BlockRaytrace raytrace(Position origin, Position target);

  @Nullable
  default MovingObjectPosition clip(Position from, Position to, BlockPosition block, boolean oppositeInsideFace) {
    return BlockClip.clipShape(this, from, to, block, oppositeInsideFace);
  }

  default boolean clip(BlockClip ray) {
    for (BoundingBox box : elementaryBoxes()) {
      if (box.clip(ray)) return true;
    }
    return false;
  }

  BoundingBox outline();

  default BlockShape optimized() {
    return BlockShapes.optimize(this);
  }

  List<BoundingBox> elementaryBoxes();

  default boolean hasFullDownFace() {
    return hasFullFace(Direction.DOWN);
  }

  default boolean hasFullFace(Direction direction) {
    if (isEmpty()) {
      return false;
    }
    if (isCubic()) {
      return true;
    }

    Axis axis = direction.axis();
    double slice = direction.axisDirection() == AxisDirection.POSITIVE ? 1.0 - 1.0E-7 : 1.0E-7;
    List<BoundingBox> face = null;
    for (BoundingBox box : elementaryBoxes()) {
      if (box.min(axis) <= slice && box.max(axis) > slice) {
        if (face == null) {
          face = new ArrayList<>();
        }
        switch (axis) {
          case X_AXIS:
            face.add(BoundingBox.fromLocalBounds(0, box.minY, box.minZ, 1, box.maxY, box.maxZ));
            break;
          case Y_AXIS:
            face.add(BoundingBox.fromLocalBounds(box.minX, 0, box.minZ, box.maxX, 1, box.maxZ));
            break;
          case Z_AXIS:
            face.add(BoundingBox.fromLocalBounds(box.minX, box.minY, 0, box.maxX, box.maxY, 1));
            break;
        }
      }
    }
    if (face == null) {
      return false;
    }
    return BlockShapes.optimizedMerge(face).isCubic();
  }

  boolean isEmpty();
  boolean isCubic();

	boolean strictlyInside(double positionX, double positionY, double positionZ);
}

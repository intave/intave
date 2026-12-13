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

import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Position;
import io.netty.buffer.ByteBuf;
import it.unimi.dsi.fastutil.doubles.DoubleSet;

import java.util.Collections;
import java.util.List;

final class EmptyBlockShape implements BlockShape {
  public static final StreamCodec<ByteBuf, ByteBuf, EmptyBlockShape> STREAM_CODEC = StreamCodec.of(new EmptyBlockShape());

  EmptyBlockShape() {}

  @Override
  public BlockShape contextualized(int posX, int posY, int posZ) {
    return this;
  }

  @Override
  public BlockShape normalized(int posX, int posY, int posZ) {
    return this;
  }

  @Override
  public void appendUnsortedCoordsTo(Direction.Axis axis, DoubleSet appendTo) {

  }

  @Override
  public boolean clip(BlockClip ray) {
    return false;
  }

  @Override
  public BlockRaytrace raytrace(Position origin, Position target) {
    return BlockRaytrace.none();
  }

  @Override
  public BoundingBox outline() {
    return BoundingBox.empty();
  }

  @Override
  public List<BoundingBox> elementaryBoxes() {
    return Collections.emptyList();
  }

  @Override
  public boolean isEmpty() {
    return true;
  }

  @Override
  public boolean isCubic() {
    return false;
  }

  @Override
  public boolean strictlyInside(double positionX, double positionY, double positionZ) {
    return false;
  }

  @Override
  public double allowedOffset(Direction.Axis axis, BoundingBox entity, double offset) {
    return offset;
  }

  @Override
  public double min(Direction.Axis axis) {
    return 0;
  }

  @Override
  public double max(Direction.Axis axis) {
    return 0;
  }

  @Override
  public boolean intersectsWith(BoundingBox boundingBox) {
    return false;
  }

  @Override
  public boolean equals(Object obj) {
    return obj instanceof EmptyBlockShape;
  }

  @Override
  public int hashCode() {
    return 0;
  }

  @Override
  public boolean hasFullDownFace() {
    return false;
  }

  @Override
  public String toString() {
    return "Empty";
  }
}

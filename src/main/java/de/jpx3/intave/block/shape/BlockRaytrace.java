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

import de.jpx3.intave.share.Direction;

public final class BlockRaytrace {
  private static final BlockRaytrace NONE = null;//new BlockRaytrace(null, Integer.MAX_VALUE);

  private final Direction direction;
  private final double lengthOffset;

  public BlockRaytrace(Direction direction, double lengthOffset) {
    this.direction = direction;
    this.lengthOffset = lengthOffset;
  }

  public BlockRaytrace minSelect(BlockRaytrace other) {
    return other == NONE ? this : other.lengthOffset < lengthOffset ? other : this;
  }

  public Direction direction() {
    return direction;
  }

  public double lengthOffset() {
    return lengthOffset;
  }

  @Override
  public boolean equals(Object obj) {
    if (this == obj) return true;
    if (obj == null || getClass() != obj.getClass()) return false;
    BlockRaytrace that = (BlockRaytrace) obj;
    if (Math.abs(lengthOffset - that.lengthOffset) > 1e-6) return false;
    return direction == that.direction;
  }

  public static BlockRaytrace none() {
    return NONE;
  }

  public static BlockRaytrace from(Direction direction, double lengthOffset) {
    return new BlockRaytrace(direction, lengthOffset);
  }
}

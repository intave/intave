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

package de.jpx3.intave.share;

import de.jpx3.intave.block.shape.BlockRaytrace;

public class MovingObjectPosition {
  private final BlockPosition blockPos;

  public MovingObjectPosition.MovingObjectType typeOfHit;
  public Direction sideHit;

  /**
   * The vector position of the hit
   */
  public RawVector3d hitVec;

  public MovingObjectPosition(RawVector3d hitVecIn, Direction facing, BlockPosition blockPosIn) {
    this(MovingObjectPosition.MovingObjectType.BLOCK, hitVecIn, facing, blockPosIn);
  }

  public MovingObjectPosition(double x, double y, double z, Direction facing, BlockPosition blockPos) {
    this(MovingObjectType.BLOCK, x, y, z, facing, blockPos);
  }

  public MovingObjectPosition(RawVector3d p_i45552_1_, Direction facing) {
    this(MovingObjectPosition.MovingObjectType.BLOCK, p_i45552_1_, facing, BlockPosition.ORIGIN);
  }

  public MovingObjectPosition(
    MovingObjectPosition.MovingObjectType typeOfHitIn,
    RawVector3d hitVecIn, Direction sideHitIn, BlockPosition blockPosIn
  ) {
    this(typeOfHitIn, hitVecIn.x, hitVecIn.y, hitVecIn.z, sideHitIn, blockPosIn);
  }

  private MovingObjectPosition(MovingObjectType typeOfHitIn, double x, double y, double z, Direction sideHitIn, BlockPosition blockPosIn) {
    this.typeOfHit = typeOfHitIn;
    this.sideHit = sideHitIn;
    this.hitVec = new RawVector3d(x, y, z);
    this.blockPos = blockPosIn;
  }

  public static MovingObjectPosition fromBlockRaytrace(BlockRaytrace blockRaytrace, Position from, Position to, BlockPosition blockPos) {
    if (blockRaytrace == null) {
      return none();
    }
    Motion direction = from.motionTo(to).normalize();
    double distance = blockRaytrace.lengthOffset();
    Position hit = from.add(direction.multiply(distance));

    return new MovingObjectPosition(
      MovingObjectType.BLOCK,
      hit.toNativeVec(),
      blockRaytrace.direction(),
      blockPos
    );
  }

  public BlockPosition getBlockPos() {
    return this.blockPos;
  }

  public static MovingObjectPosition none() {
    return null;
  }

  @Override
  public String toString() {
    return "MovingObjectPosition{"
      + "blockPos=" + this.blockPos
      + ", typeOfHit=" + this.typeOfHit
      + ", sideHit=" + this.sideHit
      + ", hitVec=" + this.hitVec
      + '}';
  }

  public enum MovingObjectType {
    MISS,
    BLOCK
  }
}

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

package de.jpx3.intave.check.interaction.interaction;

import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.MovingObjectPosition;
import de.jpx3.intave.share.RawVector3d;

import java.util.Objects;

import static de.jpx3.intave.check.interaction.interaction.InteractionType.EMPTY_INTERACT;
import static de.jpx3.intave.share.PlayerDigAction.ABORT_DESTROY_BLOCK;

public class RaytraceEvaluation {
  private final BlockInteraction origin;
  private final MovingObjectPosition raycastResult;

  public RaytraceEvaluation(BlockInteraction origin, MovingObjectPosition raycastResult) {
    this.origin = origin;
    this.raycastResult = raycastResult;
  }

  public BlockInteraction origin() {
    return origin;
  }

  public MovingObjectPosition raycastResult() {
    return raycastResult;
  }

  public BlockPosition raycastBlock() {
    return hitMiss() ? BlockPosition.ORIGIN : raycastResult.getBlockPos();
  }

  public BlockPosition targetBlock() {
    return origin.targetBlock();
  }

  public boolean facingCheckFailed() {
    if (raycastResult != null && origin.hasFacing()) {
      RawVector3d hitVec = raycastResult.hitVec;
      BlockPosition target = targetBlock();
      float f = (float) (hitVec.x() - target.getX());
      float f1 = (float) (hitVec.y() - target.getY());
      float f2 = (float) (hitVec.z() - target.getZ());
      return Math.abs(compressAndDecompress(f) - origin.facingX()) > 0.01 ||
        Math.abs(compressAndDecompress(f1) - origin.facingY()) > 0.01 ||
        Math.abs(compressAndDecompress(f2) - origin.facingZ()) > 0.01;
    }
    return false;
  }

  private float compressAndDecompress(float f) {
    byte b = (byte) (int) (f * 16.0F);
    return (float) (b & 0xFF) / 16.0F;
  }

  public boolean hitMiss() {
    return raycastResult == null || raycastResult.hitVec == RawVector3d.ZERO;
  }

  public boolean wrongBlockFace() {
    return wrongBlockFace(origin, raycastResult);
  }

  private boolean wrongBlockFace(BlockInteraction interaction, MovingObjectPosition rayTraceResult) {
    int sentIndex = interaction.targetDirectionIndex();
    int computedIndex = rayTraceResult == null ? sentIndex : rayTraceResult.sideHit.getIndex();

    // they don't send a block face here, don't make unnecessary adjustments
    if (interaction.digType() == ABORT_DESTROY_BLOCK && sentIndex == 0) {
      return false;
    }

    if (interaction.type() == EMPTY_INTERACT && sentIndex == 255) {
      return false;
    }

    return computedIndex != sentIndex;
  }

  public boolean positionMismatch() {
    BlockPosition target = targetBlock();
    if (origin.type() == EMPTY_INTERACT) {
      return target.getX() != -1 || target.getY() != -1 || target.getZ() != -1;
    }
    return !raycastBlock().equals(target);
  }

  public boolean isValid() {
    return !isInvalid();
  }

  private Boolean invalidCache = null;

  public boolean isInvalid() {
    if (invalidCache != null) {
      return invalidCache;
    }
    return invalidCache = (hitMiss() || positionMismatch() || wrongBlockFace());
  }

  @Override
  public boolean equals(Object other) {
    if (this == other) {
      return true;
    }
    if (other == null || getClass() != other.getClass()) {
      return false;
    }
    RaytraceEvaluation that = (RaytraceEvaluation) other;
    return Objects.equals(origin, that.origin) && Objects.equals(raycastResult, that.raycastResult);
  }

  @Override
  public int hashCode() {
    return Objects.hash(origin, raycastResult);
  }
}

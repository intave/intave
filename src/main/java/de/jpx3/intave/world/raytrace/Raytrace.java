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

package de.jpx3.intave.world.raytrace;

import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;

public final class Raytrace {
  /** A non-colliding marker outside the interaction-range attribute's finite [0, 64] domain. */
  public static final double MISS_DISTANCE = Double.POSITIVE_INFINITY;

  private final Position from;
  private final Position to;
  private final double reach;
  private final RangeResult rangeResult;

  public Raytrace(Position from, Position to, double distance) {
    this(from, to, distance, RangeResult.BY_DISTANCE);
  }

  Raytrace(Position from, Position to, double distance, RangeResult rangeResult) {
    this.from = from;
    this.to = to;
    this.reach = distance;
    this.rangeResult = rangeResult;
  }

  public Position from() {
    return from;
  }

  public Position to() {
    return to;
  }

  public double reach() {
    return reach;
  }

  public boolean missed() {
    return reach == MISS_DISTANCE;
  }

  /** Item picks also depend on the ray segment and the item held when attacking. */
  public boolean withinReach(double limit) {
    return rangeResult == RangeResult.BY_DISTANCE ? reach <= limit : rangeResult == RangeResult.IN_RANGE;
  }

  public static Raytrace ofNative(
    RawVector3d nativeEyeVector,
    RawVector3d nativeTargetVector,
    double reach
  ) {
    return new Raytrace(nativeEyeVector.toPosition(), nativeTargetVector == null ? null : nativeTargetVector.toPosition(), reach);
  }
}

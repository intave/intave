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

public final class AxisRotations {
  public static AxisRotation inverse(AxisRotation input) {
    if (input == AxisRotation.NONE) {
      return AxisRotation.NONE;
    } else if (input == AxisRotation.FORWARD) {
      return AxisRotation.BACKWARD;
    } else if (input == AxisRotation.BACKWARD) {
      return AxisRotation.FORWARD;
    }
    return AxisRotation.NONE;
  }

  private static final Axis[] BETTER_AXES = {Axis.X_AXIS, Axis.Y_AXIS, Axis.Z_AXIS};

  public static Axis cycle(AxisRotation rotation, Axis axis) {
    if (rotation == AxisRotation.NONE) {
      return axis;
    }
    int sign = rotation == AxisRotation.FORWARD ? 1 : -1;
    return BETTER_AXES[Math.floorMod(axis.ordinal() + sign, 3)];
  }
}

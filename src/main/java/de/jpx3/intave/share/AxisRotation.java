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

public enum AxisRotation {
  NONE {
    public int cycle(int x, int y, int z, Axis axis) {
      return axis.select(x, y, z);
    }

    public AxisRotation inverse() {
      return this;
    }
  },
  FORWARD {
    public int cycle(int x, int y, int z, Axis axis) {
      return axis.select(z, x, y);
    }

    public AxisRotation inverse() {
      return BACKWARD;
    }
  },
  BACKWARD {
    public int cycle(int x, int y, int z, Axis axis) {
      return axis.select(y, z, x);
    }

    public AxisRotation inverse() {
      return FORWARD;
    }
  };

  public static final Axis[] AXES = Axis.values();
  public static final AxisRotation[] AXIS_ROTATIONS = values();

  AxisRotation() {
  }

  public abstract int cycle(int x, int y, int z, Axis axis);

  public Axis cycle(Axis axisIn) {
    return AxisRotations.cycle(this, axisIn);
  }

  public static AxisRotation differential(Axis a, Axis b) {
    return AXIS_ROTATIONS[Math.floorMod(b.ordinal() - a.ordinal(), 3)];
  }
}


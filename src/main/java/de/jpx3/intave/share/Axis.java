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

import com.google.common.collect.Maps;

import java.util.Map;

public enum Axis {
  X_AXIS("x", Plane.HORIZONTAL) {
    public int select(int x, int y, int z) {
      return x;
    }

    public double select(double x, double y, double z) {
      return x;
    }

    @Override
    public <T> T select(T x, T y, T z) {
      return x;
    }

    @Override
    public Direction positive() {
      return Direction.EAST;
    }

    @Override
    public Direction negative() {
      return Direction.WEST;
    }
  },
  Y_AXIS("y", Plane.VERTICAL) {
    public int select(int x, int y, int z) {
      return y;
    }

    public double select(double x, double y, double z) {
      return y;
    }

    @Override
    public <T> T select(T x, T y, T z) {
      return y;
    }

    @Override
    public Direction positive() {
      return Direction.UP;
    }

    @Override
    public Direction negative() {
      return Direction.DOWN;
    }
  },
  Z_AXIS("z", Plane.HORIZONTAL) {
    public int select(int x, int y, int z) {
      return z;
    }

    public double select(double x, double y, double z) {
      return z;
    }

    @Override
    public <T> T select(T x, T y, T z) {
      return z;
    }

    @Override
    public Direction positive() {
      return Direction.SOUTH;
    }

    @Override
    public Direction negative() {
      return Direction.NORTH;
    }
  };

  private static final Map<String, Axis> NAME_LOOKUP = Maps.newHashMap();
  private final String name;
  private final Plane plane;

  Axis(String name, Plane plane) {
    this.name = name;
    this.plane = plane;
  }

  public static Axis byName(String name) {
    return name == null ? null : NAME_LOOKUP.get(name.toLowerCase());
  }

  public boolean isVertical() {
    return this.plane == Plane.VERTICAL;
  }

  public boolean isHorizontal() {
    return this.plane == Plane.HORIZONTAL;
  }

  public String toString() {
    return this.name;
  }

  public boolean appliesTo(Direction direction) {
    return direction != null && direction.axis() == this;
  }

  public Plane plane() {
    return this.plane;
  }

  public String getName() {
    return this.name;
  }

  public String getName2() {
    return this.name;
  }

  public abstract int select(int x, int y, int z);

  public abstract double select(double x, double y, double z);

  public abstract <T> T select(T x, T y, T z);

  public abstract Direction positive();

  public abstract Direction negative();

  static {
    for (Axis value : values()) {
      NAME_LOOKUP.put(value.getName2().toLowerCase(), value);
    }
  }
}

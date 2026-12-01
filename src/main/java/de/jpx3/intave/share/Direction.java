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

import com.google.common.base.Predicate;
import com.google.common.collect.Iterators;
import com.google.common.collect.Maps;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import de.jpx3.intave.codec.StreamCodec;
import org.bukkit.util.Vector;

import java.util.*;

import static de.jpx3.intave.codec.JsonStreamCodecs.enumCodec;
import static de.jpx3.intave.share.Direction.Axis.*;
import static de.jpx3.intave.share.Direction.AxisDirection.NEGATIVE;
import static de.jpx3.intave.share.Direction.AxisDirection.POSITIVE;

public enum Direction {
  DOWN(0, 1, -1, "down", NEGATIVE, Y_AXIS, new RawVector3d(0, -1, 0)),
  UP(1, 0, -1, "up", POSITIVE, Y_AXIS, new RawVector3d(0, 1, 0)),
  NORTH(2, 3, 2, "north", NEGATIVE, Z_AXIS, new RawVector3d(0, 0, -1)),
  SOUTH(3, 2, 0, "south", POSITIVE, Z_AXIS, new RawVector3d(0, 0, 1)),
  WEST(4, 5, 1, "west", NEGATIVE, X_AXIS, new RawVector3d(-1, 0, 0)),
  EAST(5, 4, 3, "east", POSITIVE, X_AXIS, new RawVector3d(1, 0, 0));

  public static final StreamCodec<JsonReader, JsonWriter, Direction> JSON_CODEC =
    enumCodec(Direction.class);

  /**
   * Ordering index for D-U-N-S-W-E
   */
  private final int index;

  /**
   * Index of the opposite Facing in the VALUES array
   */
  private final int opposite;

  /**
   * Ordering index for the HORIZONTALS field (S-W-N-E)
   */
  private final int horizontalIndex;
  private final String name;
  private final Direction.Axis axis;
  private final Direction.AxisDirection axisDirection;

  /**
   * Normalized Vector that points in the direction of this Facing
   */
  private final RawVector3d directionVec;
  private final Motion directionVecAsMotion;
  private final Vector directionVecAsVector;

  /**
   * All facings in D-U-N-S-W-E order
   */
  private static final Direction[] VALUES = new Direction[6];

  /**
   * All Facings with horizontal axis in order S-W-N-E
   */
  private static final Direction[] HORIZONTALS = new Direction[4];
  private static final Map<String, Direction> NAME_LOOKUP = Maps.newHashMap();

  Direction(int indexIn, int oppositeIn, int horizontalIndexIn, String nameIn, Direction.AxisDirection axisDirectionIn, Direction.Axis axisIn, RawVector3d directionVecIn) {
    this.index = indexIn;
    this.horizontalIndex = horizontalIndexIn;
    this.opposite = oppositeIn;
    this.name = nameIn;
    this.axis = axisIn;
    this.axisDirection = axisDirectionIn;
    this.directionVec = directionVecIn;
    this.directionVecAsMotion = directionVecIn.toMotion();
    this.directionVecAsVector = directionVecIn.convertToBukkitVec();
  }

  private static final List<Direction.Axis> YXZ_AXIS_ORDER = Collections.unmodifiableList(Arrays.asList(Y_AXIS, X_AXIS, Z_AXIS));
  private static final List<Direction.Axis> YZX_AXIS_ORDER = Collections.unmodifiableList(Arrays.asList(Y_AXIS, Z_AXIS, X_AXIS));

  public static List<Axis> axisStepOrder(Motion motion) {
    return Math.abs(motion.motionX) < Math.abs(motion.motionZ) ? YZX_AXIS_ORDER : YXZ_AXIS_ORDER;
  }

  public static Direction getFacingFromAxisDirection(Direction.Axis axisIn, Direction.AxisDirection axisDirectionIn) {
    switch (axisIn) {
      case X_AXIS:
        return axisDirectionIn == POSITIVE ? EAST : WEST;
      case Y_AXIS:
        return axisDirectionIn == POSITIVE ? UP : DOWN;
      case Z_AXIS:
      default:
        return axisDirectionIn == POSITIVE ? SOUTH : NORTH;
    }
  }

  /**
   * Get the Index of this Facing (0-5). The order is D-U-N-S-W-E
   */
  public int getIndex() {
    return this.index;
  }

  /**
   * Get the index of this horizontal facing (0-3). The order is S-W-N-E
   */
  public int getHorizontalIndex() {
    return this.horizontalIndex;
  }

  /**
   * Get the AxisDirection of this Facing.
   */
  public Direction.AxisDirection axisDirection() {
    return this.axisDirection;
  }

  /**
   * Get the opposite Facing (e.g. DOWN => UP)
   */
  public Direction getOpposite() {
    return getFront(this.opposite);
  }

  /**
   * Rotate this Facing around the given axis clockwise. If this facing cannot be rotated around the given axis, returns
   * this facing without rotating.
   */
  public Direction rotateAround(Direction.Axis axis) {
    switch (axis) {
      case X_AXIS:
        if (this != WEST && this != EAST) {
          return this.rotateX();
        }
        return this;
      case Y_AXIS:
        if (this != UP && this != DOWN) {
          return this.rotateY();
        }
        return this;
      case Z_AXIS:
        if (this != NORTH && this != SOUTH) {
          return this.rotateZ();
        }
        return this;
      default:
        throw new IllegalStateException("Unable to get CW facing for axis " + axis);
    }
  }

  /**
   * Rotate this Facing around the Y axis clockwise (NORTH => EAST => SOUTH => WEST => NORTH)
   */
  public Direction rotateY() {
    switch (this) {
      case NORTH:
        return EAST;
      case EAST:
        return SOUTH;
      case SOUTH:
        return WEST;
      case WEST:
        return NORTH;
      default:
        throw new IllegalStateException("Unable to get Y-rotated facing of " + this);
    }
  }

  /**
   * Rotate this Facing around the X axis (NORTH => DOWN => SOUTH => UP => NORTH)
   */
  private Direction rotateX() {
    switch (this) {
      case NORTH:
        return DOWN;
      case EAST:
      case WEST:
      default:
        throw new IllegalStateException("Unable to get X-rotated facing of " + this);
      case SOUTH:
        return UP;
      case UP:
        return NORTH;
      case DOWN:
        return SOUTH;
    }
  }

  /**
   * Rotate this Facing around the Z axis (EAST => DOWN => WEST => UP => EAST)
   */
  private Direction rotateZ() {
    switch (this) {
      case EAST:
        return DOWN;
      case SOUTH:
      default:
        throw new IllegalStateException("Unable to get Z-rotated facing of " + this);
      case WEST:
        return UP;
      case UP:
        return EAST;
      case DOWN:
        return WEST;
    }
  }

  /**
   * Rotate this Facing around the Y axis counter-clockwise (NORTH => WEST => SOUTH => EAST => NORTH)
   */
  public Direction rotateYCCW() {
    switch (this) {
      case NORTH:
        return WEST;
      case EAST:
        return NORTH;
      case SOUTH:
        return EAST;
      case WEST:
        return SOUTH;
      default:
        throw new IllegalStateException("Unable to get CCW facing of " + this);
    }
  }

  /**
   * Returns a offset that addresses the block in front of this facing.
   */
  public int getFrontOffsetX() {
    return this.axis == X_AXIS ? this.axisDirection.offset() : 0;
  }

  public int getFrontOffsetY() {
    return this.axis == Y_AXIS ? this.axisDirection.offset() : 0;
  }

  /**
   * Returns a offset that addresses the block in front of this facing.
   */
  public int getFrontOffsetZ() {
    return this.axis == Z_AXIS ? this.axisDirection.offset() : 0;
  }

  /**
   * Same as getName, but does not override the method from Enum.
   */
  public String getName2() {
    return this.name;
  }

  public Direction.Axis axis() {
    return this.axis;
  }

  public int offsetX() {
    return this.axis == X_AXIS ? this.axisDirection.offset() : 0;
  }

  public int offsetY() {
    return this.axis == Y_AXIS ? this.axisDirection.offset() : 0;
  }

  public int offsetZ() {
    return this.axis == Z_AXIS ? this.axisDirection.offset() : 0;
  }

  /**
   * Get the facing specified by the given name
   */
  public static Direction byName(String name) {
    return name == null ? null : NAME_LOOKUP.get(name.toLowerCase());
  }

  /**
   * Get a Facing by it's index (0-5). The order is D-U-N-S-W-E. Named getFront for legacy reasons.
   */
  public static Direction getFront(int index) {
    return VALUES[ClientMath.abs_int(index % VALUES.length)];
  }

  /**
   * Get a Facing by it's horizontal index (0-3). The order is S-W-N-E.
   */
  public static Direction getHorizontal(int p_176731_0_) {
    return HORIZONTALS[Math.abs(p_176731_0_ % HORIZONTALS.length)];
  }

  /**
   * Get the Facing corresponding to the given angle (0-360). An angle of 0 is SOUTH, an angle of 90 would be WEST.
   */
  public static Direction fromAngle(double angle) {
    return getHorizontal(ClientMath.floor(angle / 90.0D + 0.5D) & 3);
  }

  /**
   * Choose a random Facing using the given Random
   */
  public static Direction random(Random rand) {
    return values()[rand.nextInt(values().length)];
  }

  public static Direction getFacingFromVector(float p_176737_0_, float p_176737_1_, float p_176737_2_) {
    Direction enumfacing = NORTH;
    float f = Float.MIN_VALUE;
    for (Direction enumfacing1 : values()) {
      float f1 = p_176737_0_ * (float) enumfacing1.directionVec.x + p_176737_1_ * (float) enumfacing1.directionVec.y + p_176737_2_ * (float) enumfacing1.directionVec.z;
      if (f1 > f) {
        f = f1;
        enumfacing = enumfacing1;
      }
    }
    return enumfacing;
  }

  public String toString() {
    return this.name.toUpperCase(Locale.ROOT);
  }

  public String getName() {
    return this.name;
  }

  public static Direction func_181076_a(Direction.AxisDirection p_181076_0_, Direction.Axis p_181076_1_) {
    for (Direction enumfacing : values()) {
      if (enumfacing.axisDirection() == p_181076_0_ && enumfacing.axis() == p_181076_1_) {
        return enumfacing;
      }
    }

    throw new IllegalArgumentException("No such direction: " + p_181076_0_ + " " + p_181076_1_);
  }

  /**
   * Get a normalized Vector that points in the direction of this Facing.
   */
  public RawVector3d directionVector() {
    return this.directionVec;
  }

  public Motion normalMotion() {
    return this.directionVecAsMotion;
  }

  public Vector normalVec() {
    return this.directionVecAsVector;
  }

  public int normalX() {
    return this.axis == X_AXIS ? this.axisDirection.offset() : 0;
  }

  public int normalY() {
    return this.axis == Y_AXIS ? this.axisDirection.offset() : 0;
  }

  public int normalZ() {
    return this.axis == Z_AXIS ? this.axisDirection.offset() : 0;
  }

  static {
    for (Direction enumfacing : values()) {
      VALUES[enumfacing.index] = enumfacing;
      if (enumfacing.axis().isHorizontal()) {
        HORIZONTALS[enumfacing.horizontalIndex] = enumfacing;
      }
      NAME_LOOKUP.put(enumfacing.getName2().toLowerCase(), enumfacing);
    }
  }

  public enum Axis {
    X_AXIS("x", Direction.Plane.HORIZONTAL) {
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
    Y_AXIS("y", Direction.Plane.VERTICAL) {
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
    Z_AXIS("z", Direction.Plane.HORIZONTAL) {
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

    private static final Map<String, Direction.Axis> NAME_LOOKUP = Maps.newHashMap();
    private final String name;
    private final Direction.Plane plane;

    Axis(String name, Direction.Plane plane) {
      this.name = name;
      this.plane = plane;
    }

    public static Direction.Axis byName(String name) {
      return name == null ? null : NAME_LOOKUP.get(name.toLowerCase());
    }

    public boolean isVertical() {
      return this.plane == Direction.Plane.VERTICAL;
    }

    public boolean isHorizontal() {
      return this.plane == Direction.Plane.HORIZONTAL;
    }

    public String toString() {
      return this.name;
    }

    public boolean appliesTo(Direction direction) {
      return direction != null && direction.axis() == this;
    }

    public Direction.Plane plane() {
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
      for (Direction.Axis value : values()) {
        NAME_LOOKUP.put(value.getName2().toLowerCase(), value);
      }
    }
  }

  public enum AxisDirection {
    POSITIVE(1, "Towards positive"),
    NEGATIVE(-1, "Towards negative");

    private final int offset;
    private final String description;

    AxisDirection(int offset, String description) {
      this.offset = offset;
      this.description = description;
    }

    public int offset() {
      return this.offset;
    }

    public String toString() {
      return this.description;
    }
  }

  public enum Plane implements Predicate<Direction>, Iterable<Direction> {
    HORIZONTAL,
    VERTICAL;

    public Direction[] facings() {
      switch (this) {
        case HORIZONTAL:
          return new Direction[]{Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
        case VERTICAL:
          return new Direction[]{Direction.UP, Direction.DOWN};
        default:
          throw new Error("Someone's been tampering with the universe!");
      }
    }

    public Direction random(Random rand) {
      Direction[] aenumfacing = this.facings();
      return aenumfacing[rand.nextInt(aenumfacing.length)];
    }

    public boolean apply(Direction p_apply_1_) {
      return p_apply_1_ != null && p_apply_1_.axis().plane() == this;
    }

    public Iterator<Direction> iterator() {
      return Iterators.forArray(this.facings());
    }
  }
}

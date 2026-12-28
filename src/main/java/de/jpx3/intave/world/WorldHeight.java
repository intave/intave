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

package de.jpx3.intave.world;

import de.jpx3.intave.codec.NbtCodec;
import de.jpx3.intave.share.opt.CopyOnWriteIdentityMap;
import org.bukkit.World;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Objects;

import static de.jpx3.intave.codec.NbtCodecs.INTEGER;
import static de.jpx3.intave.codec.NbtCodecs.compound;
import static de.jpx3.intave.codec.NbtCodecs.requiredField;

public final class WorldHeight {
  private static final MethodHandle MINIMUM_HEIGHT_ACCESSOR = minimumHeightAccessor();
  private static final CopyOnWriteIdentityMap<World, Bounds> WORLD_BOUNDS =
    new CopyOnWriteIdentityMap<>();

  public static int minimum(World world) {
    return bounds(world).minimum;
  }

  public static int maximumExclusive(World world) {
    return bounds(world).maximumExclusive;
  }

  public static boolean contains(World world, int blockY) {
    return bounds(world).contains(blockY);
  }

  public static Bounds bounds(World world) {
    Bounds cached = WORLD_BOUNDS.get(world);
    return cached == null
      ? WORLD_BOUNDS.computeIfAbsent(world, WorldHeight::resolveBounds)
      : cached;
  }

  public static void invalidate(World world) {
    WORLD_BOUNDS.remove(Objects.requireNonNull(world, "world"));
  }

  private static Bounds resolveBounds(World world) {
    return new Bounds(resolveMinimum(world), world.getMaxHeight());
  }

  private static int resolveMinimum(World world) {
    if (MINIMUM_HEIGHT_ACCESSOR == null) {
      return 0;
    }
    try {
      return (int) MINIMUM_HEIGHT_ACCESSOR.invokeExact(world);
    } catch (Throwable throwable) {
      throw new IllegalStateException("Unable to read the world's minimum height", throwable);
    }
  }

  private static MethodHandle minimumHeightAccessor() {
    try {
      return MethodHandles.publicLookup().findVirtual(
        World.class, "getMinHeight", MethodType.methodType(int.class)
      );
    } catch (NoSuchMethodException | IllegalAccessException ignored) {
      return null;
    }
  }

  public static final class Bounds {
    public static final NbtCodec<Bounds> NBT_CODEC = compound(
      requiredField("min_y", INTEGER, bounds -> bounds.minimum),
      requiredField("height", INTEGER, bounds -> bounds.maximumExclusive - bounds.minimum),
      (minimum, height) -> new Bounds(minimum, minimum + height)
    );
    public static final Bounds UNBOUNDED = new Bounds(Integer.MIN_VALUE, Integer.MAX_VALUE);
    public final int minimum;
    public final int maximumExclusive;

    Bounds(int minimum, int maximumExclusive) {
      this.minimum = minimum;
      this.maximumExclusive = maximumExclusive;
    }

    public int sectionCount() {
      if (maximumExclusive <= minimum) {
        throw new IllegalArgumentException("Invalid dimension bounds " + minimum + " to " + maximumExclusive);
      }
      return ((maximumExclusive - 1) >> 4) + 1 - (minimum >> 4);
    }

    public boolean contains(int blockY) {
      return blockY >= minimum && blockY < maximumExclusive;
    }

    public int clamp(int blockY) {
      return Math.max(minimum, Math.min(blockY, maximumExclusive - 1));
    }
  }
}

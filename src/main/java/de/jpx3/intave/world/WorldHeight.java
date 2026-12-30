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

import static de.jpx3.intave.codec.NbtCodecs.INTEGER;
import static de.jpx3.intave.codec.NbtCodecs.compound;
import static de.jpx3.intave.codec.NbtCodecs.requiredField;

public final class WorldHeight {
  private WorldHeight() {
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

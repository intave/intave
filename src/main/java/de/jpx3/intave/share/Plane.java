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

import com.google.common.collect.Iterators;

import java.util.Iterator;
import java.util.Random;
import java.util.function.Predicate;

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

  @Override
  public boolean test(Direction direction) {
    return this.apply(direction);
  }

  public Iterator<Direction> iterator() {
    return Iterators.forArray(this.facings());
  }
}

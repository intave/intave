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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class PositionTest {
  @Test
  void relativePositionReachesEachBlockFaceFromTheCenter() {
    Position center = new Position(-2.5, 65.5, 3.5);
    for (Direction direction : Direction.values()) {
      Position face = center.relative(direction, 0.5);
      assertEquals(center.add(direction.directionVector().scale(0.5)), face);
      assertEquals(center, face.relative(direction.getOpposite(), 0.5));
    }
  }

  @Test
  void deltaUsesTheOriginalBaseAndPreservesFractionalCoordinates() {
    Position base = new Position(-5.75, 12.5, 3.125);
    Position target = new Position(1.25, -2.25, 3.125);
    PositionDeltaCodec codec = new PositionDeltaCodec();
    codec.setBase(base);

    RawVector3d delta = codec.delta(target);
    assertEquals(target, base.add(delta));
    assertEquals(base, target.subtract(delta).toPosition());
  }
}

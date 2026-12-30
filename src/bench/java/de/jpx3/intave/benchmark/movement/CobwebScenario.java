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

package de.jpx3.intave.benchmark.movement;

import de.jpx3.intave.benchmark.movement.MovementProbe.Frame;
import de.jpx3.intave.share.Position;

enum CobwebScenario {
  WALK, SPRINT, FALL_FORWARD, DROP, RECENT_PLACEMENT, HURT, STOP_ON_HIT, NO_DOWN, ASCEND, DESCEND,
  SNEAK, STOP_START, SPRINT_TOGGLE, SPRINT_JUMP, PAUSE_AT_EDGE, LAND_AND_WAIT, KNOCKBACK, VERTICAL_PUSH, FALL_SPRINT;

  boolean forward() {
    return switch (this) {
      case DROP, NO_DOWN, ASCEND, DESCEND, LAND_AND_WAIT, VERTICAL_PUSH -> false;
      default -> true;
    };
  }

  Frame start() {
    boolean grounded = forward() && this != FALL_FORWARD && this != FALL_SPRINT;
    double y = grounded ? CobwebCourse.FLOOR : CobwebCourse.FLOOR + 1.65;
    return new Frame(new Position(CobwebCourse.X, y, grounded ? 3 : 4.5), grounded, false, false, null);
  }
}

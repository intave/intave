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

import de.jpx3.intave.benchmark.movement.CobwebCourse.Input;
import de.jpx3.intave.benchmark.movement.CobwebCourse.Scenario;
import de.jpx3.intave.benchmark.movement.CobwebCourse.State;

/** Observable movement profiles from OpenAugustus f43b117, modules/modes/noweb. Timers assume 20 TPS. */
enum AugustusNoWeb implements CobwebCourse.Profile {
  VANILLA("Vanilla"),
  INTAVE_1477("Intave 14.7.7"),
  INTAVE_1473("Intave 14.7.3-b2"),
  INTAVE_3("Intave3"),
  INTAVE_2("Intave2"),
  INTAVE("Intave"),
  INTAVE_OLD("IntaveOld"),
  IGNORE("Ignore"),
  SOLID("Solid"),
  POLAR_1("Polar1");

  final String label;

  AugustusNoWeb(String label) {
    this.label = label;
  }

  boolean appliesTo(Scenario scenario) {
    if (this == VANILLA) {
      return true;
    }
    return switch (scenario) {
      case HURT, STOP_ON_HIT -> this == INTAVE_1477 || this == INTAVE_1473;
      case RECENT_PLACEMENT -> this == INTAVE || this == INTAVE_2;
      case NO_DOWN, ASCEND, DESCEND -> this != SOLID && this != IGNORE;
      case SNEAK, STOP_START, SPRINT_TOGGLE, SPRINT_JUMP, PAUSE_AT_EDGE, LAND_AND_WAIT, KNOCKBACK, VERTICAL_PUSH, FALL_SPRINT -> false;
      default -> true;
    };
  }

  @Override
  public void adjust(Scenario scenario, int tick, State state, Input input) {
    input.ignore = this == IGNORE;
    input.solid = this == SOLID;
    if (this == VANILLA || state.webTicks == 0) {
      return;
    }
    boolean placementReady = scenario != Scenario.RECENT_PLACEMENT || tick >= 12;
    switch (this) {
      case INTAVE_1477, INTAVE_1473 -> {
        int firstTick = this == INTAVE_1477 ? 5 : 2;
        boolean hurt = (scenario == Scenario.HURT || scenario == Scenario.STOP_ON_HIT) && tick >= 10 && tick < 20;
        if (state.webTicks >= firstTick && state.moving && tick % 4 != 0 && !(hurt && scenario == Scenario.STOP_ON_HIT)) {
          state.velocityZ = hurt ? 0.2F : 0.3F;
          state.airSpeed = hurt ? 0.02F : 0.08F;
        }
      }
      case INTAVE_3 -> {
        input.sneak = true;
        input.keepHorizontal = true;
        input.horizontalFactor = 1;
      }
      case INTAVE_2 -> {
        if (placementReady) {
          int period = state.sprinting ? 5 : 7;
          if (tick % period == 0) {
            input.forward = false;
          } else if (state.moving) {
            state.velocityZ = state.sprinting ? 0.7F : 0.51F;
          }
        }
      }
      case INTAVE -> {
        if (placementReady) {
          input.groundControl = false;
          input.airAcceleration = input.forward ? (state.grounded ? 0.74F : 0.68F) : 0.02F;
          if (tick % 5 == 0) {
            input.forward = false;
          }
        }
      }
      case INTAVE_OLD -> {
        if (state.grounded && input.forward) {
          input.groundControl = false;
          input.airAcceleration = 0.74F;
          input.forward = tick % 2 != 0;
        } else if (!state.grounded) {
          input.airAcceleration = 1;
          input.sneak = true;
          if (state.sprinting) {
            input.forward = false;
          }
        }
      }
      case POLAR_1 -> {
        if (state.webTicks >= 2) {
          if (state.grounded && input.forward) {
            state.velocityY = 1.0E-5;
            state.velocityZ += 0.34;
          } else if (!state.grounded) {
            input.horizontalFactor = state.airTicks > 1 ? 1 : 0.45;
          }
        }
      }
    }

    // Shared controls run after each mode's update. Vertical samples start above the floor.
    input.noDown = scenario == Scenario.NO_DOWN;
    if (state.webTicks >= 4) {
      if (scenario == Scenario.ASCEND) {
        state.velocityY = 2.4;
      } else if (scenario == Scenario.DESCEND) {
        state.velocityY = -2.4;
      }
    }
  }
}

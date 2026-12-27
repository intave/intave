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
import de.jpx3.intave.block.cache.PlaybackBlockCacheView;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.module.test.record.MaterialVariantStore;
import de.jpx3.intave.module.test.record.MovementRecording;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static de.jpx3.intave.version.MinecraftVersions.VER26_3;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;

/** Straight travel along +Z through one web. The server always sees a real, non-solid cobweb. */
final class CobwebCourse {
  static final int FLOOR = 64;
  static final int WEB_Z = 4;
  static final double X = 4.5;
  static final int TICKS = 84;
  private static final double HALF_WIDTH = 0.3F;
  private static final float GROUND_DRAG = 0.6F * 0.91F;

  enum Scenario {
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
      return new Frame(new Position(X, grounded ? FLOOR : FLOOR + 1.65, grounded ? 3 : 4.5), grounded, false, false, null);
    }
  }

  interface Profile {
    void adjust(Scenario scenario, int tick, State state, Input input);
  }

  static final class State {
    double y, z;
    double velocityY = -0.08 * 0.98F;
    double velocityZ;
    boolean grounded, sprinting, moving, wall;
    int webTicks, airTicks;
    float airSpeed = 0.02F;
    float airAcceleration = 0.02F;

    State(Frame start) {
      y = start.position().getY();
      z = start.position().getZ();
      grounded = start.grounded();
    }
  }

  static final class Input {
    boolean forward, sneak, sprint, jump, solid, ignore, keepHorizontal, noDown;
    boolean groundControl;
    float airAcceleration;
    double horizontalFactor = 0.25;

    Input(Scenario scenario, State state, int tick) {
      forward = scenario.forward();
      sneak = scenario == Scenario.DESCEND && state.webTicks >= 4;
      sprint = scenario == Scenario.SPRINT || scenario == Scenario.FALL_SPRINT;
      switch (scenario) {
        case SNEAK -> sneak = state.webTicks > 0;
        case STOP_START -> forward = tick < 8 || tick % 5 == 0;
        case SPRINT_TOGGLE -> sprint = tick % 6 >= 3;
        case SPRINT_JUMP -> {
          sprint = true;
          jump = state.grounded && state.webTicks > 2 && tick % 11 == 0;
        }
        case PAUSE_AT_EDGE -> forward = state.z < 5.26 || tick > 74;
      }
      groundControl = state.grounded;
      airAcceleration = state.airAcceleration;
    }
  }

  static PlaybackBlockCacheView world() {
    var recording = MovementRecording.create(VER_1_8, VER26_3);
    recording.collisionShapes().put(Material.STONE, Map.of(0, BlockShapes.originCube()));
    recording.collisionShapes().put(Material.COBWEB, Map.of(0, BlockShapes.emptyShape()));
    var blocks = new HashMap<BlockPosition, MaterialVariantStore>();
    for (int x = 2; x <= 6; x++) {
      for (int z = 0; z < 16; z++) {
        blocks.put(new BlockPosition(x, FLOOR - 1, z), MaterialVariantStore.of(Material.STONE, 0));
      }
    }
    blocks.put(new BlockPosition(4, FLOOR, WEB_Z), MaterialVariantStore.of(Material.COBWEB, 0));
    return new PlaybackBlockCacheView(recording, blocks);
  }

  static List<Frame> trajectory(Scenario scenario, Profile profile) {
    var state = new State(scenario.start());
    var frames = new ArrayList<Frame>();
    int duration = scenario == Scenario.LAND_AND_WAIT ? 280 : TICKS;
    for (int tick = 1; tick <= duration; tick++) {
      Motion velocity = null;
      if (tick == 12 && (scenario == Scenario.KNOCKBACK || scenario == Scenario.VERTICAL_PUSH)) {
        velocity = new Motion(0, 0.4, scenario == Scenario.KNOCKBACK ? 0.4 : 0);
        state.velocityY = velocity.motionY();
        state.velocityZ = velocity.motionZ();
      }
      var input = new Input(scenario, state, tick);
      profile.adjust(scenario, tick, state, input);
      advance(state, input);
      frames.add(new Frame(new Position(X, state.y, state.z), state.grounded, state.sprinting, input.sneak, velocity));
      if (state.z > WEB_Z + 2.5) {
        break;
      }
    }
    return frames;
  }

  private static void advance(State state, Input input) {
    // Independent 1.8 travel model. Contact during this move affects the following tick.
    boolean inWeb = state.webTicks > 0 && !input.ignore && !input.solid;
    state.sprinting = input.sprint && input.forward && !input.sneak && !state.wall;
    float drag = input.groundControl ? GROUND_DRAG : 0.91F;
    float acceleration = input.groundControl
      ? (state.sprinting ? 0.13F : 0.1F) * (0.16277136F / (drag * drag * drag))
      : input.airAcceleration;
    double vy = Math.abs(state.velocityY) < 0.005 ? 0 : state.velocityY;
    double vz = Math.abs(state.velocityZ) < 0.005 ? 0 : state.velocityZ;
    if (input.jump) {
      vy = 0.42F;
      if (state.sprinting) {
        vz += 0.2F;
      }
    }
    if (input.forward) {
      vz += (input.sneak ? 0.3F : 1F) * 0.98F * acceleration;
    }
    double dz = inWeb ? vz * input.horizontalFactor : vz;
    double dy = inWeb ? vy * (double) 0.05F : vy;
    if (input.noDown && dy < 0) {
      dy = 0;
    }

    boolean aboveWeb = state.z + HALF_WIDTH > WEB_Z && state.z - HALF_WIDTH < WEB_Z + 1;
    double floor = input.solid && aboveWeb && state.y >= FLOOR + 1 ? FLOOR + 1 : FLOOR;
    state.grounded = state.y + dy < floor;
    state.y = Math.max(floor, state.y + dy);
    state.wall = input.solid && state.y < FLOOR + 1 && state.z <= WEB_Z - HALF_WIDTH && state.z + dz > WEB_Z - HALF_WIDTH;
    state.z = state.wall ? WEB_Z - HALF_WIDTH : state.z + dz;
    state.velocityZ = state.wall || (inWeb && !input.keepHorizontal) ? 0 : vz * drag;
    state.velocityY = ((state.grounded || inWeb ? 0 : vy) - 0.08) * 0.98F;
    state.airAcceleration = state.sprinting ? (float) (state.airSpeed * 1.3) : state.airSpeed;
    state.moving = input.forward;
    state.airTicks = state.grounded ? 0 : state.airTicks + 1;
    boolean touching = state.z + HALF_WIDTH > WEB_Z + 0.001 && state.z - HALF_WIDTH < WEB_Z + 0.999
      && state.y < FLOOR + 0.999;
    state.webTicks = touching && !input.ignore && !input.solid ? state.webTicks + 1 : 0;
  }
}

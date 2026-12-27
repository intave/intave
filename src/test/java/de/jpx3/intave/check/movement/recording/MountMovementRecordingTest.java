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

package de.jpx3.intave.check.movement.recording;

import de.jpx3.intave.check.movement.simulator.Simulators;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class MountMovementRecordingTest {
  @TestFactory
  List<DynamicTest> camelTravelMatchesEveryRecordedMove() {
    return Arrays.asList(
      travel("camel_board_air", 50, true),
      travel("camel_dash_again", 114),
      travel("camel_husk_jump", 82),
      travel("camel_husk_step", 44),
      travel("camel_husk_walk", 116),
      travel("camel_husk_water", 84),
      travel("camel_jump_boost", 74),
      travel("camel_jump_honey", 62),
      travel("camel_jump_run", 104),
      travel("camel_scale", 44),
      travel("camel_sprint", 124),
      travel("camel_stands_up", 94),
      travel("camel_tp", 54),
      travel("camel_wall", 64),
      travel("camel_water", 109)
    );
  }

  @TestFactory
  List<DynamicTest> happyGhastTravelMatchesEveryRecordedMove() {
    return Arrays.asList(
      travel("ghast_board_land", 50, true),
      travel("ghast_fly", 174),
      travel("ghast_harness_off", 25, true),
      travel("ghast_speed", 64),
      travel("ghast_tp", 64),
      travel("ghast_up", 94),
      travel("ghast_vel", 54),
      travel("ghast_view", 74),
      travel("ghast_wall", 84),
      travel("ghast_water", 84)
    );
  }

  @TestFactory
  List<DynamicTest> nautilusTravelMatchesEveryRecordedMove() {
    return Arrays.asList(
      travel("nautilus_board_land", 50, true),
      travel("nautilus_dash", 79),
      travel("nautilus_land", 74),
      travel("nautilus_surface", 74),
      travel("nautilus_swim", 111),
      travel("nautilus_vel", 34),
      travel("nautilus_view", 54),
      travel("nautilus_wall", 84),
      travel("zombie_nautilus_dash", 79),
      travel("zombie_nautilus_swim", 111)
    );
  }

  @TestFactory
  List<DynamicTest> equineTravelMatchesEveryRecordedMove() {
    return Arrays.asList(
      travel("donkey_jump_1_16", 82),
      travel("donkey_step", 44),
      travel("donkey_water", 84),
      travel("donkey_water_1_21_11", 84),
      travel("horse_fast_step", 44),
      travel("horse_fast_walk", 116),
      travel("horse_flow", 74),
      travel("horse_geyser", 104),
      travel("horse_honey", 54),
      travel("horse_ice", 114),
      travel("horse_jump1", 40),
      travel("horse_jump10", 49),
      travel("horse_jump25", 64),
      travel("horse_jump_back", 47),
      travel("horse_jump_boost", 74),
      travel("horse_jump_boost_1_16", 74),
      travel("horse_jump_run", 104),
      travel("horse_jump_twice", 94),
      travel("horse_jump_water", 54),
      travel("horse_ladder", 64),
      travel("horse_scale", 44),
      travel("horse_slime", 84),
      travel("horse_slow_step", 44),
      travel("horse_slow_walk", 116),
      travel("horse_speed", 69),
      travel("horse_step", 54),
      travel("horse_tp", 54),
      travel("horse_tp_1_16", 54),
      travel("horse_vel", 69),
      travel("horse_view", 64),
      travel("horse_wall", 64),
      travel("horse_water", 109),
      travel("horse_web", 54),
      travel("horse_web_1_12", 54),
      travel("mule_jump", 82),
      travel("mule_walk", 116),
      travel("mule_water", 84),
      travel("skeleton_horse_jump", 82),
      travel("skeleton_horse_water", 84),
      travel("skeleton_horse_walk", 116),
      travel("zombie_horse_jump", 82),
      travel("zombie_horse_walk", 116)
    );
  }

  @TestFactory
  List<DynamicTest> boardingTransfersControlToTheHorse() {
    return Arrays.asList(
      travel("horse_board_air", 50, true),
      travel("horse_board_land", 49, true),
      travel("horse_board_water", 50, true)
    );
  }

  @TestFactory
  List<DynamicTest> pigTravelMatchesEveryRecordedMove() {
    return Arrays.asList(
      travel("pig_board_land", 50, true),
      travel("pig_board_water", 50, true),
      travel("pig_boost", 105),
      travel("pig_boost_turn", 55),
      travel("pig_boost_turn_1_12", 55),
      travel("pig_flow", 74),
      travel("pig_ice", 114),
      travel("pig_idle", 34),
      travel("pig_ladder", 64),
      travel("pig_lava", 64),
      travel("pig_off_on", 54, true),
      travel("pig_scale", 44),
      travel("pig_slime", 84),
      travel("pig_speed", 69),
      travel("pig_step", 53),
      travel("pig_stick_away", 45),
      travel("pig_vel", 69),
      travel("pig_walk", 126),
      travel("pig_wall", 64),
      travel("pig_wall_1_16", 64),
      travel("pig_water_exit", 34, true),
      travel("pig_web", 54),
      travel("pig_web_1_12", 54)
    );
  }

  @TestFactory
  List<DynamicTest> striderTravelMatchesEveryRecordedMove() {
    return Arrays.asList(
      travel("strider_board_land", 50, true),
      travel("strider_board_lava", 49, true),
      travel("strider_boost", 105),
      travel("strider_boost_turn", 55),
      travel("strider_ice", 114),
      travel("strider_idle", 34),
      travel("strider_ladder", 64),
      travel("strider_lava", 64),
      travel("strider_lava_deep", 64),
      travel("strider_lava_walk", 64),
      travel("strider_lava_walk_1_16", 64),
      travel("strider_off_on", 54, true),
      travel("strider_scale", 44),
      travel("strider_shallow", 54),
      travel("strider_shore", 104),
      travel("strider_speed", 69),
      travel("strider_step", 54),
      travel("strider_stick_away", 44),
      travel("strider_tp_rel", 39),
      travel("strider_vel", 69),
      travel("strider_walk", 126),
      travel("strider_wall", 64),
      travel("strider_water_exit", 66, true),
      travel("strider_web", 54)
    );
  }

  private DynamicTest travel(String scene, int expectedMoves) {
    return travel(scene, expectedMoves, false);
  }

  private DynamicTest travel(String scene, int expectedMoves, boolean includesOnFootMoves) {
    return DynamicTest.dynamicTest(scene, () -> {
      String path = "physics_test_runs/vehicle/" + scene + ".ptr";
      int[] moves = {0};
      MovementRecordingPhysicsTests.processRecordingResource(path, (tick, simulation, actual) -> {
        if (includesOnFootMoves && !simulation.environment().isInVehicle()) {
          return;
        }
        assertEquals(Simulators.MOUNT, simulation.environment().simulator(), "Simulator at frame " + tick);
        assertEquals(0.0, simulation.offsetMotion().distance(actual), 1.0E-4, "Displacement at frame " + tick);
        moves[0]++;
      });
      assertEquals(expectedMoves, moves[0], path);
    });
  }
}

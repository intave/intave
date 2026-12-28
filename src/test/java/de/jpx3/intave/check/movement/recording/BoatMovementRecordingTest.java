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

import de.jpx3.intave.check.movement.evaluation.DefaultSimulationEvaluator;
import de.jpx3.intave.check.movement.simulator.BoatSimulator;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class BoatMovementRecordingTest {
  @TestFactory
  List<DynamicTest> boatTravelMatchesEveryRecordedMove() {
    return List.of(
      boatTravel("all_keys_land", 114),
      boatTravel("all_keys_water", 114),
      boatTravel("blue_ice", 109),
      boatTravel("canal_flow", 114),
      boatTravel("fall_stone", 79),
      boatTravel("fall_water_high", 134),
      boatTravel("honey_slide", 124),
      boatTravel("land", 140),
      boatTravel("launch", 136),
      boatTravel("long_turn", 164),
      boatTravel("look_aside", 84),
      boatTravel("look_aside_water", 94),
      boatTravel("shallow_flow", 144),
      boatTravel("wall", 144),
      boatTravel("waterfall", 134)
    );
  }

  @TestFactory
  List<DynamicTest> waterCurrentsOnTranslated1_16_5() {
    return List.of(
      boatTravel("canal_flow_1_16_5", 114, 1.0E-8),
      boatTravel("sponge_1_16_5", 48, 1.0E-8),
      boatTravel("steps_down_1_16_5", 124, 1.0E-8)
    );
  }

  @Test
  void translated1_12_2KeepsHorizontalDriftAfterTheSpongeDrainsTheWater() throws IOException {
    List<Integer> checked = new ArrayList<>();
    MovementRecordingPhysicsTests.processRecordingResource("physics_test_runs/vehicle/boat_sponge_1_12_2.ptr", (tick, simulation, actual) -> {
      assertEquals(0, simulation.offsetMotion().horizontalDistance(actual), 1.0E-10, "Drift at frame " + tick);
      assertEquals(actual.motionY(), simulation.offsetMotion().motionY(), 1.0E-4, "Buoyancy at frame " + tick);
      checked.add(tick);
    });
    assertEquals(48, checked.size());
  }

  private DynamicTest boatTravel(String scene, int expectedMoves) {
    return boatTravel(scene, expectedMoves, 1.0E-10);
  }

  private DynamicTest boatTravel(String scene, int expectedMoves, double tolerance) {
    return DynamicTest.dynamicTest(scene, () -> {
      String path = "physics_test_runs/vehicle/boat_" + scene + ".ptr";
      int[] moves = {0};
      MovementRecordingPhysicsTests.processRecordingResource(path, (tick, simulation, actual) -> {
        assertEquals(0.0, simulation.offsetMotion().distance(actual), tolerance, "Displacement at frame " + tick);
        moves[0]++;
      });
      assertEquals(expectedMoves, moves[0], path);
    });
  }

  @Test
  void floatingBelowZeroUsesTheLocalWaterSurface() throws IOException {
    List<Integer> floating = new ArrayList<>();
    MovementRecordingPhysicsTests.processRecordingResource("physics_test_runs/vehicle/boat_below_zero.ptr", (tick, simulation, actual) -> {
      var environment = simulation.environment();
      if (environment.boatStatus() != BoatSimulator.Status.IN_WATER || environment.previousBoatStatus() != BoatSimulator.Status.IN_WATER) {
        return;
      }
      assertEquals(-56 + 8.0 / 9.0, environment.boatWaterLevel(), 1.0E-5);
      assertEquals(actual.motionY(), simulation.offsetMotion().motionY(), 0.001, "Buoyancy at frame " + tick);
      floating.add(tick);
    });
    assertTrue(floating.size() >= 80);
  }

  @Test
  void successiveWaterLandingsStartAtTheNewSurface() throws IOException {
    List<Integer> landings = new ArrayList<>();
    MovementRecordingPhysicsTests.processRecordingResource("physics_test_runs/vehicle/boat_successive_water_drops.ptr", (tick, simulation, actual) -> {
      var environment = simulation.environment();
      assertEquals(actual.motionY(), simulation.offsetMotion().motionY(), 1.0E-6, "Vertical motion at frame " + tick);
      if (environment.previousBoatStatus() != BoatSimulator.Status.IN_AIR || environment.boatStatus() != BoatSimulator.Status.IN_WATER) {
        return;
      }
      landings.add(tick);
      double surface = 37 - 3 * landings.size();
      assertEquals(surface - 0.5625 + 0.101, environment.verifiedLastPositionY() + actual.motionY(), 1.0E-6);
      assertEquals(0, simulation.actualMotion().motionY(), 1.0E-6);
    });
    assertEquals(8, landings.size());
  }

  @Test
  void enteringWaterAfterAFallMovesTheHullWithoutAddingVerticalSpeed() throws IOException {
    var evaluator = new DefaultSimulationEvaluator();
    List<Integer> checked = new ArrayList<>();
    MovementRecordingPhysicsTests.processRecordingResource("physics_test_runs/vehicle/boat_packed_ice_to_water.ptr", (tick, simulation, actual) -> {
      if (tick < 56 || tick > 59) {
        return;
      }
      var environment = simulation.environment();
      assertEquals(BoatSimulator.Status.IN_WATER, environment.boatStatus());
      assertEquals(actual.motionY(), simulation.offsetMotion().motionY(), 1.0E-6);
      if (tick == 56) {
        assertEquals(BoatSimulator.Status.IN_AIR, environment.previousBoatStatus());
        assertEquals(-0.3415, actual.motionY(), 1.0E-6);
        assertEquals(0, simulation.actualMotion().motionY(), 1.0E-6);
        assertEquals(0, evaluator.calculateVerticalViolationIncrease(
          environment.user(), environment, simulation.offsetMotion().motionY(), false, true, new HashSet<>()
        ));
        assertTrue(evaluator.calculateVerticalViolationIncrease(
          environment.user(), environment, 0, false, true, new HashSet<>()
        ) > 0);
      }
      checked.add(tick);
    });
    assertEquals(List.of(56, 57, 58, 59), checked);
  }

  @Test
  void stoneBeyondTheHullDoesNotSlowABoatOnNarrowBlueIce() throws IOException {
    List<Integer> crossings = new ArrayList<>();
    MovementRecordingPhysicsTests.processRecordingResource("physics_test_runs/vehicle/boat_narrow_blue_ice.ptr", (tick, simulation, actual) -> {
      var environment = simulation.environment();
      // At Z 125 the path narrows to one column of ice, with an air gap on each side before the stone.
      if (environment.verifiedLastPositionZ() < 126) {
        return;
      }
      assertEquals(0.989F, environment.boatGlide(), 1.0E-6F, "Blue ice drag at frame " + tick);
      assertEquals(actual.motionZ(), simulation.offsetMotion().motionZ(), 1.0E-6);
      crossings.add(tick);
    });
    assertTrue(crossings.size() >= 80);
  }

  @Test
  void leavingPackedIceSwitchesToAirDragUntilTheBoatLands() throws IOException {
    var evaluator = new DefaultSimulationEvaluator();
    List<BoatSimulator.Status> contacts = new ArrayList<>();
    MovementRecordingPhysicsTests.processRecordingResource("physics_test_runs/vehicle/boat_packed_ice_ledge.ptr", (tick, simulation, actual) -> {
      var environment = simulation.environment();
      assertEquals(actual.motionZ(), simulation.offsetMotion().motionZ(), 1.0E-6, "Coasting at frame " + tick);
      if (tick == 88 || tick == 89) {
        assertTrue(simulation.result().onGround());
        assertTrue(simulation.offsetMotion().isZero());
        assertEquals(tick == 88 ? 0.000217926 : 0.000130756, simulation.actualMotion().motionZ(), 1.0E-9);
        assertEquals(-0.04, simulation.actualMotion().motionY(), 1.0E-6);
      }
      var status = environment.boatStatus();
      if (!contacts.isEmpty() && contacts.getLast() == status) {
        return;
      }
      contacts.add(status);
      var predicted = simulation.offsetMotion();
      assertEquals(0, evaluator.calculateHorizontalViolationIncrease(
        environment.user(), environment, predicted.motionX(), predicted.motionZ(),
        actual.motionX(), actual.motionZ(), false, false, new HashSet<>()
      ), "Ledge displacement at frame " + tick);
      if (status == BoatSimulator.Status.IN_AIR) {
        assertEquals(49, tick);
        assertEquals(-0.04, actual.motionY(), 1.0E-6);
      }
    });
    assertEquals(List.of(BoatSimulator.Status.ON_LAND, BoatSimulator.Status.IN_AIR, BoatSimulator.Status.ON_LAND), contacts);
  }

  @Test
  void lookingToTheSideDoesNotSteerTheBoat() throws IOException {
    var evaluator = new DefaultSimulationEvaluator();
    List<Integer> strokes = new ArrayList<>();
    MovementRecordingPhysicsTests.processRecordingResource("physics_test_runs/vehicle/boat_looking_sideways.ptr", (tick, simulation, actual) -> {
      if (simulation.configuration().forward() == 0) {
        return;
      }
      var environment = simulation.environment();
      var movement = environment.user().meta().movement();
      assertEquals(45, Math.abs(movement.vehicleRotation().yaw() - movement.rotationYaw()), 0.1);
      var predicted = simulation.offsetMotion();
      assertEquals(0, evaluator.calculateHorizontalViolationIncrease(
        environment.user(), environment, predicted.motionX(), predicted.motionZ(),
        actual.motionX(), actual.motionZ(), false, false, new HashSet<>()
      ), "Looking sideways at frame " + tick);
      assertEquals(0, predicted.motionX(), 1.0E-6);
      assertEquals(actual.motionZ(), predicted.motionZ(), 1.0E-6);
      strokes.add(tick);
    });
    assertEquals(52, strokes.size());
  }

  @Test
  void pressingAndReleasingForwardChangesThrustOnTheNextBoatTick() throws IOException {
    var evaluator = new DefaultSimulationEvaluator();
    List<Integer> changes = new ArrayList<>();
    MovementRecordingPhysicsTests.processRecordingResource("physics_test_runs/vehicle/boat_paddle_input.ptr", (tick, simulation, actual) -> {
      var environment = simulation.environment();
      var movement = environment.user().meta().movement();
      var predicted = simulation.offsetMotion();
      assertEquals(BoatSimulator.Status.IN_WATER, environment.boatStatus());
      assertEquals(actual.motionZ(), predicted.motionZ(), 1.0E-6, "Paddle displacement at frame " + tick);
      if (movement.input.forward() != simulation.configuration().forward()) {
        changes.add(tick);
        assertEquals(0, evaluator.calculateHorizontalViolationIncrease(
          environment.user(), environment, predicted.motionX(), predicted.motionZ(),
          actual.motionX(), actual.motionZ(), false, false, new HashSet<>()
        ));
        assertTrue(evaluator.calculateHorizontalViolationIncrease(
          environment.user(), environment, predicted.motionX(), predicted.motionZ(),
          actual.motionX(), actual.motionZ() + 0.1, false, false, new HashSet<>()
        ) > 0);
      }
    });
    assertEquals(List.of(24, 76), changes);
  }
}

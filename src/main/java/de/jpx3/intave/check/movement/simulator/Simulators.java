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

package de.jpx3.intave.check.movement.simulator;

import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.module.tracker.entity.Entity;

import java.util.Arrays;
import java.util.List;

public final class Simulators {
  public static final Simulator PLAYER = new BaseSimulator();
  public static final Simulator ELYTRA = new ElytraSimulator();
  public static final Simulator HORSE = new HorseSimulator();
  public static final Simulator MOUNT = new MountSimulator();
  public static final Simulator BOAT = new BoatSimulator();

  private static final List<Simulator> ALL_SIMULATORS = Arrays.asList(PLAYER, ELYTRA, HORSE, BOAT, MOUNT);

  public static List<Simulator> simulators() {
    return ALL_SIMULATORS;
  }

  public static Simulator selectFor(SimulationEnvironment environment) {
    if (environment.isInVehicle() && environment.user().meta().protocol().supportsVehicleMovePackets()) {
      Entity vehicle = environment.vehicle();
      if (vehicle.typeData().isBoat()) {
        return BOAT;
      }
      return environment.mount() != null ? MOUNT : HORSE;
    }
    boolean elytraMovement = environment.shouldHaveFallFlyingPose()
      && !environment.inWater()
      && !environment.inLava();
    if (elytraMovement) {
      return ELYTRA;
    }
    return PLAYER;
  }
}

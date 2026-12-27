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

package de.jpx3.intave.check.network.protocol;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.List;

import static de.jpx3.intave.check.network.protocol.LegacyMovementScenarios.movement;

final class MovementPacketTest {
  @TestFactory
  List<DynamicTest> legacyMovement() {
    return List.of(
      movement("Uncertain footing preserves the client ground flag", LegacyMovementScenarios::uncertainFooting),
      movement("Only definite support counts near a ledge", LegacyMovementScenarios::ledgeUncertainty),
      movement("Simulated floor contact corrects ground flags", LegacyMovementScenarios::simulatedGroundFlags),
      movement("Steering follows mount acknowledgements", LegacyMovementScenarios::steeringAcrossMountChanges),
      movement("A short ride can end before the first reply", LegacyMovementScenarios::steeringDuringShortRide),
      movement("Respawn retires steering on acknowledgement", LegacyMovementScenarios::steeringAcrossRespawn)
    );
  }
}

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

import static de.jpx3.intave.check.network.protocol.LegacyBlockScenarios.block;
import static de.jpx3.intave.check.network.protocol.LegacyCombatScenarios.combat;
import static de.jpx3.intave.check.network.protocol.LegacyMiningScenarios.mining;

final class RespawnTest {
  @TestFactory
  List<DynamicTest> clientStateAcrossRespawn() {
    return List.of(
      block("Respawn clears position uncertainty on acknowledgement", LegacyBlockScenarios::reachAcrossRespawn),
      combat("In-flight actions cannot prime the new player", LegacyCombatScenarios::actionsAcrossRespawn),
      mining("In-flight starts cannot complete after acknowledgement", LegacyMiningScenarios::miningDuringRespawn),
      mining("Only a forwarded respawn interrupts a break", LegacyMiningScenarios::miningAcrossRespawn)
    );
  }
}

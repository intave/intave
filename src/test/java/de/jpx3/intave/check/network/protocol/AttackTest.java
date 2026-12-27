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

import static de.jpx3.intave.check.network.protocol.LegacyInventoryScenarios.inventory;
import static de.jpx3.intave.check.network.protocol.LegacyReachScenarios.reach;

final class AttackTest {
  @TestFactory
  List<DynamicTest> legacyAttacks() {
    return List.of(
      reach("Each click can attack in the same tick", LegacyReachScenarios::separateSwings),
      reach("A held attack consumes its swing", LegacyReachScenarios::heldAttackConsumesSwing),
      reach("Respawn discards pending attacks", LegacyReachScenarios::attacksAcrossRespawn),
      reach("Respawn expires unused swings", LegacyReachScenarios::swingsAcrossRespawn),
      reach("Large fireballs have a one-block pick margin", LegacyReachScenarios::fireballPickMargin),
      reach("A fireball can enter reach after spawn", LegacyReachScenarios::movingFireball),
      reach("Redirection invalidates the fireball trajectory", LegacyReachScenarios::redirectedFireball),
      reach("Unconfirmed fireball motion remains uncertain", LegacyReachScenarios::unconfirmedFireballPosition),
      inventory("The first attack after closing is legal", LegacyInventoryScenarios::attackAfterInventoryClose),
      inventory("Respawn closes the inventory before combat resumes", LegacyInventoryScenarios::attackAfterRespawn)
    );
  }
}

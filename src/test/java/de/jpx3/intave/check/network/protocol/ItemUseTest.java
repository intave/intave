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

import static de.jpx3.intave.check.network.protocol.LegacyItemScenarios.item;

final class ItemUseTest {
  @TestFactory
  List<DynamicTest> legacyItemUse() {
    return List.of(
      item("Dropping the last item ends use", c -> c.dropRemainingItems(false)),
      item("Dropping the entire stack ends use", c -> c.dropRemainingItems(true)),
      item("Respawn starts a new slot history", LegacyItemScenarios::slotsAcrossRespawn),
      item("Invalid direct use cannot start or restart the hand", LegacyItemScenarios::invalidDirectUse)
    );
  }
}

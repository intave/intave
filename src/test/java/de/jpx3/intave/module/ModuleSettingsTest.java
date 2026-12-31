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

package de.jpx3.intave.module;

import org.junit.jupiter.api.Test;

import static de.jpx3.intave.module.BootSegment.STAGE_7;
import static de.jpx3.intave.module.BootSegment.STAGE_9;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ModuleSettingsTest {
  @Test
  void modulesLoadWhenTheyBootByDefault() {
    ModuleSettings settings = ModuleSettings.builder().bootAt(STAGE_9).build();
    assertFalse(settings.readyToLoad(STAGE_7));
    assertTrue(settings.readyToLoad(STAGE_9));
    assertTrue(settings.readyForEnable(STAGE_9));
  }

  @Test
  void loadingEarlyDoesNotEnableListenersEarly() {
    ModuleSettings settings = ModuleSettings.builder().loadAt(STAGE_7).bootAt(STAGE_9).build();
    assertTrue(settings.readyToLoad(STAGE_7));
    assertFalse(settings.readyForEnable(STAGE_7));
    assertFalse(settings.readyToLoad(STAGE_9));
    assertTrue(settings.readyForEnable(STAGE_9));
  }

  @Test
  void rejectsLoadingAfterEnable() {
    assertThrows(IllegalStateException.class, () -> ModuleSettings.builder().loadAt(STAGE_9).bootAt(STAGE_7).build());
  }
}

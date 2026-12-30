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

package de.jpx3.intave.config;

import de.jpx3.intave.resource.Resource;
import de.jpx3.intave.resource.Resources;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class PunishmentDefaultsTest {
  @Test
  void simpleCommandNameReachesAdvancedSettingsWithoutChangingTheCommandTemplates() {
    var config = Resources.memoryResource();
    config.write("command-name: 'staff-ac'\n");
    var settings = SimpleToAdvancedConfigConverter.convert(ConfigSection.load(config));
    assertEquals("staff-ac", settings.getString("command.name"));
    assertEquals("/intave cps", settings.getString("command.reroute./cps"));
  }

  @Test
  void bothDefaultConfigsUseTimedConsoleBansAndAdvancedThresholdsResolveThem() {
    var kick = "intave ban {player} 30s";
    var ban = "intave ban {player} 12h";
    var simple = ConfigSchema.SIMPLE.defaults();
    assertEquals(List.of(kick), simple.getStringList("kick-commands"));
    assertEquals(List.of(ban), simple.getStringList("ban-commands"));
    assertFalse(simple.contains("rejoin-delay"));

    var modern = read(Resources.resourceFromJar("config-15.yml"));
    assertEquals(List.of(kick), modern.getStringList("commands.kick"));
    assertEquals(List.of(ban), modern.getStringList("commands.ban"));

    var thresholds = SimpleToAdvancedConfigConverter.convert(simple);
    assertFalse(thresholds.contains("rejoin"));
    assertTrue(thresholds.getStringList("check.killaura.thresholds.50").contains(kick));
    assertTrue(thresholds.getStringList("check.timer.thresholds.100").contains(ban));
  }

  private static ConfigSection read(Resource resource) {
    return ConfigSection.load(resource);
  }
}

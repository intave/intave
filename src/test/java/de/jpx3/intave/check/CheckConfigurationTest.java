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

package de.jpx3.intave.check;

import de.jpx3.intave.command.TestCommandRegistration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class CheckConfigurationTest {
  @Test
  void renamedCommandsKeepConfiguredPunishmentsAndStaffAlertsWorking() throws Exception {
    try (var registration = new TestCommandRegistration("guard")) {
      var configuration = new YamlConfiguration();
      configuration.set("thresholds.10", "intave ban {player} 30s");
      configuration.set("thresholds.20", List.of("iac internals sendnotify {player}", "say intave ban", "ban {player}"));
      var thresholds = settingsFor(configuration, "movement").defaultThresholds();
      assertEquals(List.of("guard ban {player} 30s"), thresholds.get(10));
      assertEquals(List.of("guard internals staffalert {player}", "say intave ban", "ban {player}"), thresholds.get(20));
    }
  }

  @Test
  void upgradesOldStaffThresholdsWithoutRewritingMessageText() {
    YamlConfiguration configuration = new YamlConfiguration();
    configuration.set("thresholds.10", "intave internals sendnotify &c{player} moved");
    configuration.set("thresholds.20", List.of("iac internals sendnotify {player}", "say intave internals sendnotify"));
    var thresholds = settingsFor(configuration, "movement").defaultThresholds();
    assertEquals(List.of("intave internals staffalert &c{player} moved"), thresholds.get(10));
    assertEquals(List.of("iac internals staffalert {player}", "say intave internals sendnotify"), thresholds.get(20));
  }

  @Test
  void heuristicsUsesLegacyClassicSettingsAsFallback() {
    YamlConfiguration configuration = new YamlConfiguration();
    configuration.set("classic.attack-accuracy", 7);
    configuration.set("classic.thresholds.20", "legacy-command");

    CheckConfiguration.CheckSettings settings = settingsFor(configuration, "killaura");

    assertEquals(7, settings.intBy("attack-accuracy"));
    assertEquals(
      Collections.singletonList("legacy-command"),
      settings.defaultThresholds().get(20)
    );
    assertTrue(settings.has("attack-accuracy"));
    assertTrue(settings.has("thresholds"));
  }

  @Test
  void currentHeuristicsSettingsTakePrecedenceOverLegacySettings() {
    YamlConfiguration configuration = new YamlConfiguration();
    configuration.set("attack-accuracy", 4);
    configuration.set("thresholds.20", "current-command");
    configuration.set("classic.attack-accuracy", 7);
    configuration.set("classic.thresholds.20", "legacy-command");

    CheckConfiguration.CheckSettings settings = settingsFor(configuration, "killaura");

    assertEquals(4, settings.intBy("attack-accuracy"));
    assertEquals(
      Collections.singletonList("current-command"),
      settings.defaultThresholds().get(20)
    );
  }

  @Test
  void placementAnalysisUsesLegacyOnPremiseThresholdsAsFallback() {
    YamlConfiguration configuration = new YamlConfiguration();
    configuration.set("cloud-thresholds.on-premise.200", "legacy-command");

    CheckConfiguration.CheckSettings settings = settingsFor(
      configuration,
      "scaffold"
    );

    assertEquals(
      Collections.singletonList("legacy-command"),
      settings.defaultThresholds().get(200)
    );
  }

  @Test
  void spearSwapUsesAutoclickerThresholdsWhenAnOldConfigLacksThem() {
    YamlConfiguration configuration = new YamlConfiguration();
    configuration.set("thresholds.100", "autoclicker-command");
    assertEquals(
      Collections.singletonList("autoclicker-command"),
      settingsFor(configuration, "autoclicker").thresholdsBy("spear-swap.thresholds").get(100)
    );

    configuration.set("spear-swap.thresholds.50", "spear-command");
    assertEquals(
      Collections.singletonMap(50, Collections.singletonList("spear-command")),
      settingsFor(configuration, "autoclicker").thresholdsBy("spear-swap.thresholds")
    );
  }

  private static CheckConfiguration.CheckSettings settingsFor(
    YamlConfiguration configuration,
    String configurationKey
  ) {
    Map<String, Object> mappings = new HashMap<>();
    for (String key : configuration.getKeys(true)) {
      mappings.put(key, configuration.get(key));
    }
    return new CheckConfiguration.CheckSettings(
      mappings,
      configurationKey,
      configurationKey
    );
  }
}

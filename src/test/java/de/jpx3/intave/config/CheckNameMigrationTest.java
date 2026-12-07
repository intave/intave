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

import com.google.common.io.ByteArrayDataOutput;
import com.google.common.io.ByteStreams;
import de.jpx3.intave.access.check.Check;
import de.jpx3.intave.user.storage.ShortTermViolationStorage;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

final class CheckNameMigrationTest {
  @Test
  void bundledSettingsAndPublicApiUseTheSameCheckNames() {
    Set<String> names = Set.of("Autoclicker", "Hitbox", "Killaura", "Movement", "Interaction",
      "Scaffold", "Inventory", "Protocol", "Timer", "Cloud");
    assertEquals(names, Arrays.stream(Check.values()).map(Check::typeName).collect(Collectors.toSet()));
    Set<String> keys = names.stream().map(Check::canonicalKey).collect(Collectors.toSet());
    assertEquals(keys, bundledYaml("advanced.yml").getConfigurationSection("check").getKeys(false));
    assertEquals(keys, bundledYaml("trustfactor.yml").getKeys(false));
  }

  @Test
  void legacySettingsKeepIndependentSwitchesAndThresholds() {
    YamlConfiguration config = new YamlConfiguration();
    config.set("check.clickpatterns.enabled", false);
    config.set("check.clickpatterns.thresholds.50", "pattern command");
    config.set("check.clickspeedlimiter.enabled", true);
    config.set("check.clickspeedlimiter.max-cps", 28);
    config.set("check.clickspeedlimiter.thresholds.50", "speed command");
    config.set("check.interactionraytrace.enabled", true);
    config.set("check.breakspeedlimiter.enabled", false);
    config.set("check.heuristics.classic.attack-accuracy", 7);
    config.set("check.physics.mitigation", "SILENT");
    config.set("check.movement.mitigation", "CAREFUL");

    ConfigurationService.migrateCheckNames(config);
    ConfigurationService.migrateCheckNames(config);

    assertTrue(config.getBoolean("check.autoclicker.enabled"));
    assertFalse(config.getBoolean("check.autoclicker.patterns.enabled"));
    assertTrue(config.getBoolean("check.autoclicker.speed-limit.enabled"));
    assertEquals(28, config.getInt("check.autoclicker.speed-limit.max-cps"));
    assertEquals("pattern command", config.getString("check.autoclicker.thresholds.50"));
    assertEquals("speed command", config.getString("check.autoclicker.speed-limit.thresholds.50"));
    assertTrue(config.getBoolean("check.interaction.raytrace.enabled"));
    assertFalse(config.getBoolean("check.interaction.break-speed.enabled"));
    assertEquals(7, config.getInt("check.killaura.classic.attack-accuracy"));
    assertEquals("CAREFUL", config.getString("check.movement.mitigation"));
  }

  @Test
  void recoversOldViolationLevelsInSeparateThresholds() {
    ShortTermViolationStorage legacy = new ShortTermViolationStorage();
    legacy.setViolation("clickpatterns", "thresholds", 11);
    legacy.setViolation("clickspeedlimiter", "thresholds", 17);
    legacy.setViolation("interactionraytrace", "thresholds", 23);
    legacy.setViolation("breakspeedlimiter", "thresholds", 31);
    legacy.setViolation("attackraytrace", "applicable-thresholds.reach", 37);
    ByteArrayDataOutput bytes = ByteStreams.newDataOutput();
    legacy.writeTo(bytes);
    ShortTermViolationStorage upgraded = new ShortTermViolationStorage();
    upgraded.readFrom(ByteStreams.newDataInput(bytes.toByteArray()));

    assertEquals(Map.of("thresholds", 11d, "speed-limit.thresholds", 17d), upgraded.violationsFor("autoclicker"));
    assertEquals(Map.of("thresholds", 23d, "break-speed.thresholds", 31d), upgraded.violationsFor("interaction"));
    assertEquals(37d, upgraded.violationLevelAt("hitbox", "applicable-thresholds.reach"));
  }

  private static YamlConfiguration bundledYaml(String name) {
    return YamlConfiguration.loadConfiguration(new InputStreamReader(
      CheckNameMigrationTest.class.getResourceAsStream("/" + name), StandardCharsets.UTF_8));
  }
}

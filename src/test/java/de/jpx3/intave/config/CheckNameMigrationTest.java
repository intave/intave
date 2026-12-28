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

import ac.intave.access.check.Check;
import com.google.common.io.ByteArrayDataOutput;
import com.google.common.io.ByteStreams;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.user.storage.ShortTermViolationStorage;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

final class CheckNameMigrationTest {
  @Test
  void bundledSettingsAndPublicApiUseTheSameCheckNames() {
    Set<String> names = Set.of("Autoclicker", "Filter", "Hitbox", "Killaura", "Movement", "Interaction",
      "Scaffold", "Inventory", "Protocol", "Timer", "Cloud", "Macro");
    assertEquals(names, Arrays.stream(Check.values()).map(Check::typeName).collect(Collectors.toSet()));
    Set<String> keys = names.stream().map(Check::canonicalKey).collect(Collectors.toSet());
    assertEquals(keys, bundledYaml("advanced.yml").getConfigurationSection("check").getKeys(false));
    assertEquals(keys, bundledYaml("trustfactor.yml").getKeys(false));
  }

  @Test
  void macroHasIndependentBundledSettings() {
    for (String file : new String[]{"advanced.yml", "thresholds-15.yml"}) {
      var config = bundledYaml(file);
      assertTrue(config.getBoolean("check.macro.enabled"), file);
      assertTrue(config.getConfigurationSection("check.macro.statistics").getKeys(false).isEmpty(), file);
      assertFalse(config.contains("check.timer.statistics"), file);
      assertEquals(Set.of("50", "100"), config.getConfigurationSection("check.macro.thresholds").getKeys(false), file);
      assertFalse(config.contains("check.autoclicker.spear-swap"), file);
    }
    assertEquals(6, bundledYaml("trustfactor.yml").getIntegerList("macro.prevention-activation").size());
  }

  @Test
  void movesVelocityCommandsWithoutChangingTimerOrSpearSwapThresholds() {
    var config = new YamlConfiguration();
    config.set("check.timer.statistics.30", "velocity");
    config.set("check.timer.thresholds.100", "timer");
    config.set("check.timer.microblink.20", "blink");
    config.set("check.autoclicker.enabled", true);
    config.set("check.autoclicker.spear-swap.thresholds.50", "spear");

    ConfigurationService.migrateCheckNames(config);
    ConfigurationService.migrateCheckNames(config);

    assertTrue(config.getBoolean("check.macro.enabled"));
    assertEquals("velocity", config.getString("check.macro.statistics.30"));
    assertEquals("spear", config.getString("check.macro.thresholds.50"));
    assertEquals("timer", config.getString("check.timer.thresholds.100"));
    assertEquals("blink", config.getString("check.timer.microblink.20"));
    assertFalse(config.contains("check.timer.statistics"));
  }

  @Test
  void migratesTimerOnlySettingsAndRespectsExplicitMacroOverrides() {
    var config = new YamlConfiguration();
    config.set("check.timer.statistics.30", "velocity");
    ConfigurationService.migrateCheckNames(config);
    assertTrue(config.getBoolean("check.macro.enabled"));
    assertEquals("velocity", config.getString("check.macro.statistics.30"));

    config.set("check.macro.enabled", false);
    config.set("check.macro.statistics.30", "new command");
    config.set("check.timer.statistics.30", "old command");
    ConfigurationService.migrateCheckNames(config);
    assertEquals(false, config.get("check.macro.enabled"));
    assertEquals("new command", config.getString("check.macro.statistics.30"));
    assertFalse(config.contains("check.timer.statistics"));
  }

  @Test
  void promotesSpearSwapAndKeepsDedicatedCommandsAndDisabledState() {
    var config = new YamlConfiguration();
    config.set("check.autoclicker.enabled", true);
    config.set("check.autoclicker.thresholds.100", "autoclicker");
    config.set("check.autoclicker.spear-swap.enabled", false);
    config.set("check.autoclicker.spear-swap.thresholds.50", "spear");
    ConfigurationService.migrateCheckNames(config);
    ConfigurationService.migrateCheckNames(config);
    assertEquals(false, config.get("check.macro.enabled"));
    assertEquals(Map.of("50", "spear"), config.getConfigurationSection("check.macro.thresholds").getValues(false));
    assertFalse(config.contains("check.autoclicker.spear-swap"));
    assertEquals("autoclicker", config.getString("check.autoclicker.thresholds.100"));
  }

  @Test
  void preservesSharedCommandsAndRespectsExplicitMacroSettings() {
    var config = new YamlConfiguration();
    config.set("check.autoclicker.enabled", false);
    config.set("check.autoclicker.thresholds.100", "old command");
    ConfigurationService.migrateCheckNames(config);
    assertEquals(false, config.get("check.macro.enabled"));
    assertEquals("old command", config.getString("check.macro.thresholds.100"));
    config.set("check.macro.enabled", true);
    config.set("check.macro.thresholds.100", "new command");
    config.set("check.autoclicker.spear-swap.thresholds.100", "legacy");
    ConfigurationService.migrateCheckNames(config);
    assertTrue(config.getBoolean("check.macro.enabled"));
    assertEquals("new command", config.getString("check.macro.thresholds.100"));
  }

  @Test
  void bundledInteractionSettingsUseOneSetOfThresholds() {
    for (String file : new String[]{"advanced.yml", "thresholds-15.yml"}) {
      var interaction = bundledYaml(file).getConfigurationSection("check.interaction");
      assertNotNull(interaction, file);
      assertTrue(interaction.getBoolean("enabled"), file);
      assertTrue(interaction.getBoolean("raytrace.enabled"), file);
      assertEquals(Set.of("50", "100"), interaction.getConfigurationSection("thresholds").getKeys(false), file);
      assertFalse(interaction.contains("break-speed"), file);
    }
  }

  @Test
  void legacySettingsKeepIndependentAutoclickerPartsAndUnifyInteraction() {
    YamlConfiguration config = new YamlConfiguration();
    config.set("check.clickpatterns.enabled", false);
    config.set("check.clickpatterns.thresholds.50", "pattern command");
    config.set("check.clickspeedlimiter.enabled", true);
    config.set("check.clickspeedlimiter.max-cps", 28);
    config.set("check.clickspeedlimiter.thresholds.50", "speed command");
    config.set("check.interactionraytrace.enabled", true);
    config.set("check.interactionraytrace.thresholds.100", "raytrace command");
    config.set("check.breakspeedlimiter.enabled", false);
    config.set("check.breakspeedlimiter.thresholds.100", "break command");
    config.set("check.heuristics.classic.attack-accuracy", 7);
    config.set("check.physics.mitigation", "SILENT");
    config.set("check.movement.mitigation", "CAREFUL");
    config.set("check.filters.enabled", false);
    config.set("check.filters.vanish", true);

    ConfigurationService.migrateCheckNames(config);
    ConfigurationService.migrateCheckNames(config);

    assertTrue(config.getBoolean("check.autoclicker.enabled"));
    assertFalse(config.getBoolean("check.autoclicker.patterns.enabled"));
    assertTrue(config.getBoolean("check.autoclicker.speed-limit.enabled"));
    assertEquals(28, config.getInt("check.autoclicker.speed-limit.max-cps"));
    assertEquals("pattern command", config.getString("check.autoclicker.thresholds.50"));
    assertEquals("speed command", config.getString("check.autoclicker.speed-limit.thresholds.50"));
    assertTrue(config.getBoolean("check.interaction.raytrace.enabled"));
    assertFalse(config.contains("check.interaction.break-speed"));
    assertEquals("raytrace command", config.getString("check.interaction.thresholds.100"));
    assertEquals(7, config.getInt("check.killaura.classic.attack-accuracy"));
    assertEquals("CAREFUL", config.getString("check.movement.mitigation"));
    assertEquals("filter", Check.canonicalKey("Filters"));
    assertEquals(false, config.get("check.filter.enabled"));
    assertEquals(true, config.get("check.filter.vanish"));
    assertFalse(config.contains("check.filters"));
  }

  @Test
  void oldBreakSpeedSettingsCannotOverrideInteractionOrItsRaytraceSwitch() {
    YamlConfiguration config = new YamlConfiguration();
    config.set("check.interaction.enabled", true);
    config.set("check.interaction.raytrace.enabled", false);
    config.set("check.interaction.thresholds.50", "shared command");
    config.set("check.interaction.break-speed.enabled", false);
    config.set("check.interaction.break-speed.thresholds.100", "break command");

    ConfigurationService.migrateCheckNames(config);

    assertTrue(config.getBoolean("check.interaction.enabled"));
    assertFalse(config.getBoolean("check.interaction.raytrace.enabled"));
    assertFalse(config.contains("check.interaction.break-speed"));
    assertEquals(Map.of("50", "shared command"), config.getConfigurationSection("check.interaction.thresholds").getValues(false));
  }

  @Test
  void limiterOnlyConfigurationKeepsItsCommandsUnderInteraction() {
    YamlConfiguration config = new YamlConfiguration();
    config.set("check.breakspeedlimiter.enabled", true);
    config.set("check.breakspeedlimiter.thresholds.100", "break command");

    ConfigurationService.migrateCheckNames(config);
    ConfigurationService.migrateCheckNames(config);

    assertTrue(config.getBoolean("check.interaction.enabled"));
    assertFalse(config.getBoolean("check.interaction.raytrace.enabled"));
    assertEquals("break command", config.getString("check.interaction.thresholds.100"));
    assertFalse(config.contains("check.interaction.break-speed"));
    assertFalse(config.contains("check.breakspeedlimiter"));
  }

  @Test
  void existingFilterSettingsSurviveTheUpgradeAndExplicitCheckSettingsTakePrecedence() {
    YamlConfiguration config = new YamlConfiguration();
    config.set("filter.health", true);
    config.set("filter.vanish", false);
    config.set("command.hide", false);
    config.set("filter.command", true);
    ConfigurationService.migrateFilterSettings(config);
    assertTrue(config.getBoolean("check.filter.enabled"));
    assertTrue(config.getBoolean("check.filter.health"));
    assertFalse(config.getBoolean("check.filter.vanish"));
    assertTrue(config.getBoolean("check.filter.command"));

    config.set("check.filter.enabled", false);
    config.set("check.filter.health", false);
    config.set("check.filter.vanish", true);
    config.set("check.filter.command", false);
    ConfigurationService.migrateFilterSettings(config);
    assertFalse(config.getBoolean("check.filter.enabled"));
    assertFalse(config.getBoolean("check.filter.health"));
    assertTrue(config.getBoolean("check.filter.vanish"));
    assertFalse(config.getBoolean("check.filter.command"));
  }

  @Test
  void recoversTheHighestLevelForEachCheckAcrossLegacyAndCurrentThresholds() {
    ShortTermViolationStorage legacy = new ShortTermViolationStorage();
    legacy.setViolation("clickpatterns", "thresholds", 11);
    legacy.setViolation("clickspeedlimiter", "thresholds", 17);
    legacy.setViolation("autoclicker", "spear-swap.thresholds", 28);
    legacy.setViolation("macro", "thresholds", 18);
    legacy.setViolation("timer", "statistics", 32);
    legacy.setViolation("timer", "microblink", 12);
    legacy.setViolation("timer", "thresholds", 7);
    legacy.setViolation("macro", "statistics", 26);
    legacy.setViolation("interactionraytrace", "thresholds", 23);
    legacy.setViolation("breakspeedlimiter", "thresholds", 31);
    legacy.setViolation("interaction", "thresholds", 29);
    legacy.setViolation("interaction", "break-speed.thresholds", 41);
    legacy.setViolation("attackraytrace", "applicable-thresholds.reach", 37);
    ByteArrayDataOutput bytes = ByteStreams.newDataOutput();
    legacy.writeTo(bytes);
    ShortTermViolationStorage upgraded = new ShortTermViolationStorage();
    upgraded.readFrom(ByteStreams.newDataInput(bytes.toByteArray()));

    assertEquals(Map.of("thresholds", 11d, "speed-limit.thresholds", 17d), upgraded.violationsFor("autoclicker"));
    assertEquals(Map.of("thresholds", 28d, "statistics", 32d), upgraded.violationsFor("macro"));
    assertEquals(Map.of("thresholds", 7d, "microblink", 12d), upgraded.violationsFor("timer"));
    assertEquals(Map.of("thresholds", 41d), upgraded.violationsFor("interaction"));
    assertEquals("thresholds", Check.canonicalThreshold("BreakSpeedLimiter", null));
    assertEquals("thresholds", Check.canonicalThreshold("Interaction", "break-speed.thresholds"));
    assertEquals(37d, upgraded.violationLevelAt("hitbox", "applicable-thresholds.reach"));
  }

  private static YamlConfiguration bundledYaml(String name) {
    return YamlConfiguration.loadConfiguration(new StringReader(Resources.resourceFromJarOrBuild(name).readAsString()));
  }
}

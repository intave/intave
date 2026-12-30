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
import de.jpx3.intave.resource.Resource;
import de.jpx3.intave.resource.Resources;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

final class PastConfigurationMigrationTest {
  @TempDir
  File directory;

  @TestFactory
  Stream<DynamicTest> historicalConfigurations() {
    // Each line names a revision and, for old selectors, the settings shipped in the same commit.
    List<String> entries = Resources.resourceFromJarOrTestBuild("past_configs/index.txt").readLines();
    assertEquals(192, entries.size());
    return entries.stream().map(entry -> {
      String[] files = entry.split(" ");
      return DynamicTest.dynamicTest(files[0], () -> verify(files));
    });
  }

  private void verify(String[] files) throws InvalidConfigurationException {
    String name = files[0];
    String fileName = name.split("_", 3)[2];
    String yaml = fixture(name);
    File folder = new File(directory, name);
    assertTrue(folder.mkdir());

    // A stray B after the "!!" key made this revision invalid until 411494ccb8a1.
    if (name.equals("2021-10-22_e8cb9293a6f3_settings.yml")) {
      assertThrows(InvalidConfigurationException.class, () -> bukkitValues(yaml));
      Resource settings = file(folder, fileName);
      settings.write(yaml);
      var loader = new ConfigurationLoader(folder);
      assertTrue(loader.fetchConfiguration().keys().isEmpty());
      assertEquals(fileName, loader.invalidConfigurationFile());
      assertEquals(yaml, ConfigSection.readText(settings));
      return;
    }

    ConfigSection original = ConfigSection.parse(yaml);
    String converted = original.toYaml();
    assertEquals(bukkitValues(yaml), bukkitValues(converted));
    assertEquals(original, ConfigSection.parse(converted));

    if (original.contains("config-identifier")) {
      assertEquals(ConfigSelection.LEGACY, ConfigSelection.from(original));
      Resource selector = file(folder, fileName);
      selector.write(yaml);
      if (files.length == 2) {
        String legacy = fixture(files[1]);
        verifyMigration(folder, "settings.yml", legacy, ConfigSection.parse(legacy));
      } else {
        // The first selector had no accompanying settings or punishment commands.
        assertEquals("2020-12-26_0809ae5bbaa7_config.yml", name);
        assertEquals("example-001", original.getString("config-identifier"));
        var loader = new ConfigurationLoader(folder);
        assertFalse(loader.fetchConfiguration().contains("check"));
        assertNull(loader.invalidConfigurationFile());
        assertFalse(file(folder, "settings.yml").available());
      }
      assertEquals(yaml, ConfigSection.readText(selector));
      return;
    }

    switch (fileName) {
      case "config.yml" -> verifyMigration(folder, "config.yml", yaml, original);
      case "advanced.yml", "advanced.draft.yml" -> {
        file(folder, "config.yml").write("config: ADVANCED\n");
        verifyMigration(folder, "advanced.yml", yaml, original);
      }
      case "config-internal.yml", "settings.yml", "proposed-new-config.yml" ->
        verifyMigration(folder, "settings.yml", yaml, original);
      case "14.0.0.yml", "14-0-0.yml", "trustfactor.yml", "language.yml", "config-15.yml", "thresholds-15.yml" -> {
        // These bundled resources only migrate from Bukkit's YAML reader to DazzleConf.
      }
      default -> throw new AssertionError(fileName);
    }
  }

  private static void verifyMigration(File folder, String name, String yaml, ConfigSection original) {
    Resource target = file(folder, name);
    target.write(yaml);
    ConfigSection settings = load(folder);
    String upgraded = ConfigSection.readText(target);
    boolean simple = name.equals("config.yml");
    original.set(simple ? "crystal-optimizers" : "compatibility.crystal-optimizers", "DETECT_AND_BLOCK");
    assertEquals(original, ConfigSection.load(target));
    assertEquals("DETECT_AND_BLOCK", settings.getString("compatibility.crystal-optimizers"));
    assertEquals(settings, load(folder));
    assertEquals(upgraded, ConfigSection.readText(target));
    ConfigSchema.ADVANCED.read(settings);

    if (simple) {
      verifySimple(original, settings);
      target.write(upgraded.replace("config: THIS", "config: ADVANCED"));
      assertEquals(settings, load(folder));
      assertEquals(settings, ConfigSection.load(file(folder, "advanced.yml")));
    } else {
      verifyChecks(original, settings);
    }
  }

  private static Map<String, Object> bukkitValues(String yaml) throws InvalidConfigurationException {
    var bukkit = new YamlConfiguration();
    bukkit.loadFromString(yaml);
    var values = bukkit.getValues(true);
    values.values().removeIf(ConfigurationSection.class::isInstance);
    // One physics2 command list ends with an empty dash. Bukkit's command reader skips nulls.
    values.replaceAll((key, value) -> value instanceof List<?> list
      ? list.stream().filter(Objects::nonNull).toList() : value);
    return values;
  }

  private static void verifySimple(ConfigSection original, ConfigSection settings) {
    assertEquals(original.getString("prefix"), settings.getString("layout.prefix"));
    assertEquals(original.getString("verbose"), settings.getString("layout.verbose"));
    assertEquals(original.getString("verbose-rtl", ""), settings.getString("layout.verbose-rtl"));
    assertEquals(original.getString("command-name", "intave"), settings.getString("command.name"));
    assertEquals(original.getString("movement-mm", original.getString("physics-mm")), settings.getString("check.movement.mitigation"));
    assertEquals(original.getString("privacy", "BEST_DETECTION"), settings.getString("check.cloud.privacy-mode"));
    assertEquals(original.getString("cloud-token", "ct_EXAMPLE-TOKEN"), settings.getString("check.cloud.token"));
    assertEquals(original.get("timer-tolerance"), settings.get("check.timer.tolerance"));
    var kick = new ArrayList<>(List.of(Thresholds.STORE_LOG, Thresholds.KICK_ALERT));
    kick.addAll(original.getStringList("kick-commands"));
    assertEquals(kick, settings.getStringList("check.killaura.thresholds.50"));
    var ban = new ArrayList<>(List.of(Thresholds.BAN_ALERT));
    ban.addAll(original.getStringList("ban-commands"));
    assertEquals(ban, settings.getStringList("check.timer.thresholds.100"));
    String expanded = settings.toYaml();
    assertFalse(expanded.contains(Thresholds.KICK));
    assertFalse(expanded.contains(Thresholds.BAN));
  }

  private static void verifyChecks(ConfigSection original, ConfigSection settings) {
    for (String key : original.keys()) {
      if (!key.equals("check")) {
        assertEquals(original.get(key), settings.get(key), key);
      }
    }
    for (String key : List.of("health", "vanish")) {
      assertEquals(original.getBoolean("check.filter." + key, original.getBoolean("filter." + key)),
        settings.get("check.filter." + key), key);
    }
    assertEquals(original.getBoolean("check.filter.command", original.getBoolean("filter.command")
      || original.getBoolean("command.hide", true)), settings.get("check.filter.command"));
    assertTrue(settings.getBoolean("check.filter.enabled"));

    ConfigSection checks = original.section("check");
    if (checks == null) {
      return;
    }
    ConfigSection migrated = settings.section("check");
    for (String name : checks.keys()) {
      ConfigSection check = checks.section(name);
      if (check == null) {
        continue;
      }
      String key = Check.canonicalKey(name);
      if (!name.equals(key)) {
        assertFalse(migrated.contains(name), name);
      }
      switch (name.toLowerCase(Locale.ROOT)) {
        case "clickspeedlimiter" -> assertEquals(check, migrated.get("autoclicker.speed-limit"), name);
        case "clickpatterns" -> {
          assertEquals(check.get("enabled"), migrated.get("autoclicker.patterns.enabled"));
          for (String field : check.keys()) {
            assertEquals(check.get(field), migrated.get("autoclicker." + field), field);
          }
        }
        case "interactionraytrace" -> {
          assertTrue(migrated.getBoolean("interaction.raytrace.enabled"));
          assertEquals(check.get("thresholds"), migrated.get("interaction.thresholds"));
        }
        case "breakspeedlimiter" -> assertFalse(migrated.contains("interaction.break-speed"));
        case "interaction" -> {
          assertEquals(check.get("raytrace"), migrated.get("interaction.raytrace"));
          assertEquals(check.get("thresholds"), migrated.get("interaction.thresholds"));
          assertFalse(migrated.contains("interaction.break-speed"));
        }
        case "autoclicker" -> {
          assertEquals(check.get("speed-limit"), migrated.get("autoclicker.speed-limit"));
          assertEquals(check.get("thresholds"), migrated.get("autoclicker.thresholds"));
          assertFalse(migrated.contains("autoclicker.spear-swap"));
          if (check.contains("spear-swap")) {
            assertEquals(check.get("spear-swap.thresholds"), migrated.get("macro.thresholds"));
          }
        }
        default -> assertEquals(check, migrated.get(key), name);
      }
    }
  }

  private static String fixture(String name) {
    Resource fixture = Resources.resourceFromJarOrTestBuild("past_configs/" + name);
    assertTrue(fixture.available(), name);
    return ConfigSection.readText(fixture);
  }

  private static ConfigSection load(File folder) {
    var loader = new ConfigurationLoader(folder);
    ConfigSection settings = loader.fetchConfiguration();
    assertNull(loader.invalidConfigurationFile());
    ConfigurationService.migrateCheckNames(settings);
    ConfigurationService.migrateFilterSettings(settings);
    return settings;
  }

  private static Resource file(File folder, String name) {
    return Resources.resourceFromFile(new File(folder, name));
  }
}

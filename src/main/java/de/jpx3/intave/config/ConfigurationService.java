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

import de.jpx3.intave.access.check.Check;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.Locale;

public class ConfigurationService {
  private final ConfigSelectionResolver resolver = new ConfigSelectionResolver();
  private YamlConfiguration configuration;
  private String invalidConfigurationFile;

  public void init() {
    loadConfiguration();
  }

  private void loadConfiguration() {
    ConfigurationLoader loader = resolver.resolve().loader();
    configuration = loader.fetchConfiguration();
    migrateCheckNames(configuration);
    migrateFilterSettings(configuration);
    invalidConfigurationFile = resolver.invalidConfigurationFile();
    if (invalidConfigurationFile == null) {
      invalidConfigurationFile = loader.invalidConfigurationFile();
    }
  }

  public YamlConfiguration configuration() {
    return configuration;
  }

  public String invalidConfigurationFile() {
    return invalidConfigurationFile;
  }

  public void shutdown() {
    // load config again on shutdown
    // this will generate an advanced.yml file when
    // selection changed while Intave was still running
    loadConfiguration();
  }

  static void migrateCheckNames(YamlConfiguration configuration) {
    ConfigurationSection checks = configuration.getConfigurationSection("check");
    if (checks == null) {
      return;
    }
    mergeLegacyChecks(checks, "autoclicker", "clickpatterns", "patterns", "clickspeedlimiter", "speed-limit");
    mergeLegacyChecks(checks, "interaction", "interactionraytrace", "raytrace", "breakspeedlimiter", "break-speed");
    for (String name : checks.getKeys(false)) {
      Check check = Check.fromName(name);
      if (check == null) {
        continue;
      }
      String key = check.typeName().toLowerCase(Locale.ROOT);
      ConfigurationSection legacy = checks.getConfigurationSection(name);
      if (legacy != null && !name.equals(key)) {
        if (!checks.contains(key)) {
          copySettings(legacy, checks.createSection(key));
        }
        checks.set(name, null);
      }
    }
    ConfigurationSection interaction = checks.getConfigurationSection("interaction");
    if (interaction != null && interaction.contains("break-speed")) {
      // Prefer the shared commands. Old limiter-only configurations have no parent thresholds.
      ConfigurationSection legacy = interaction.getConfigurationSection("break-speed.thresholds");
      if (!interaction.contains("thresholds") && legacy != null) {
        copySettings(legacy, interaction.createSection("thresholds"));
      }
      interaction.set("break-speed", null);
    }
  }

  static void migrateFilterSettings(YamlConfiguration configuration) {
    if (!configuration.contains("check.filter.enabled")) {
      configuration.set("check.filter.enabled", true);
    }
    for (String name : new String[]{"health", "vanish"}) {
      if (!configuration.contains("check.filter." + name)) {
        configuration.set("check.filter." + name, configuration.getBoolean("filter." + name));
      }
    }
    if (!configuration.contains("check.filter.command")) {
      configuration.set("check.filter.command",
        configuration.getBoolean("filter.command") || configuration.getBoolean("command.hide", true));
    }
  }

  private static void mergeLegacyChecks(
    ConfigurationSection checks, String name, String primaryName, String primaryPart, String limiterName, String limiterPart
  ) {
    ConfigurationSection primary = checks.getConfigurationSection(primaryName);
    ConfigurationSection limiter = checks.getConfigurationSection(limiterName);
    if (primary == null && limiter == null) {
      return;
    }
    ConfigurationSection group = checks.getConfigurationSection(name);
    if (group != null) {
      if (limiter != null && !group.contains(limiterPart)) {
        copySettings(limiter, group.createSection(limiterPart));
        group.set(limiterPart + ".enabled", legacyCheckEnabled(limiter));
      }
      return;
    }
    group = checks.createSection(name);
    if (primary != null) {
      copySettings(primary, group);
    }
    if (limiter != null) {
      copySettings(limiter, group.createSection(limiterPart));
    }
    boolean primaryEnabled = legacyCheckEnabled(primary);
    boolean limiterEnabled = legacyCheckEnabled(limiter);
    boolean enabled = primaryEnabled || limiterEnabled;
    group.set("enabled", enabled);
    // If both were disabled, a runtime enable should still activate the configured parts.
    group.set(primaryPart + ".enabled", primary != null && (primaryEnabled || !enabled));
    group.set(limiterPart + ".enabled", limiter != null && (limiterEnabled || !enabled));
  }

  private static boolean legacyCheckEnabled(ConfigurationSection section) {
    Object value = section == null ? null : section.get("enabled");
    return value instanceof Number ? ((Number) value).intValue() != 0 : Boolean.parseBoolean(String.valueOf(value));
  }

  private static void copySettings(ConfigurationSection source, ConfigurationSection target) {
    for (String key : source.getKeys(false)) {
      ConfigurationSection child = source.getConfigurationSection(key);
      if (child == null) {
        target.set(key, source.get(key));
      } else {
        copySettings(child, target.createSection(key));
      }
    }
  }
}

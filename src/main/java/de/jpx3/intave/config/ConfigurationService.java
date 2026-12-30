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
import de.jpx3.intave.IntavePlugin;

import java.util.Locale;

public class ConfigurationService {
  private ConfigSection configuration;
  private String invalidConfigurationFile;

  public void init() {
    loadConfiguration();
  }

  private void loadConfiguration() {
    ConfigurationLoader loader = new ConfigurationLoader(IntavePlugin.singletonInstance().dataFolder());
    configuration = loader.fetchConfiguration();
    migrateCheckNames(configuration);
    migrateFilterSettings(configuration);
    invalidConfigurationFile = loader.invalidConfigurationFile();
  }

  public ConfigSection configuration() {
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

  static void migrateCheckNames(ConfigSection configuration) {
    ConfigSection checks = configuration.section("check");
    if (checks == null) {
      return;
    }
    mergeLegacyChecks(checks, "autoclicker", "clickpatterns", "patterns", "clickspeedlimiter", "speed-limit");
    mergeLegacyChecks(checks, "interaction", "interactionraytrace", "raytrace", "breakspeedlimiter", "break-speed");
    for (String name : checks.keys()) {
      Check check = Check.fromName(name);
      if (check == null) {
        continue;
      }
      String key = check.typeName().toLowerCase(Locale.ROOT);
      ConfigSection legacy = checks.section(name);
      if (legacy != null && !name.equals(key)) {
        if (!checks.contains(key)) {
          copySettings(legacy, checks.createSection(key));
        }
        checks.set(name, null);
      }
    }
    migrateSpearSwap(checks);
    migrateVelocityStatistics(checks);
    ConfigSection interaction = checks.section("interaction");
    if (interaction != null && interaction.contains("break-speed")) {
      // Prefer the shared commands. Old limiter-only configurations have no parent thresholds.
      ConfigSection legacy = interaction.section("break-speed.thresholds");
      if (!interaction.contains("thresholds") && legacy != null) {
        copySettings(legacy, interaction.createSection("thresholds"));
      }
      interaction.set("break-speed", null);
    }
  }

  private static void migrateSpearSwap(ConfigSection checks) {
    ConfigSection autoclicker = checks.section("autoclicker");
    if (autoclicker == null) {
      return;
    }
    ConfigSection spearSwap = autoclicker.section("spear-swap");
    if (!checks.contains("macro")) {
      ConfigSection macro = checks.createSection("macro");
      boolean enabled = legacyCheckEnabled(autoclicker)
        && (spearSwap == null || !spearSwap.contains("enabled") || legacyCheckEnabled(spearSwap));
      macro.set("enabled", enabled);
      ConfigSection thresholds = autoclicker.section("spear-swap.thresholds");
      if (thresholds == null) {
        thresholds = autoclicker.section("thresholds");
      }
      if (thresholds != null) {
        copySettings(thresholds, macro.createSection("thresholds"));
      }
    }
    autoclicker.set("spear-swap", null);
  }

  private static void migrateVelocityStatistics(ConfigSection checks) {
    ConfigSection statistics = checks.section("timer.statistics");
    if (statistics == null) {
      return;
    }
    if (!checks.contains("macro")) {
      checks.set("macro.enabled", true);
    }
    if (!checks.contains("macro.statistics")) {
      copySettings(statistics, checks.createSection("macro.statistics"));
    }
    checks.set("timer.statistics", null);
  }

  static void migrateFilterSettings(ConfigSection configuration) {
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
    ConfigSection checks, String name, String primaryName, String primaryPart, String limiterName, String limiterPart
  ) {
    ConfigSection primary = legacyCheck(checks, primaryName);
    ConfigSection limiter = legacyCheck(checks, limiterName);
    if (primary == null && limiter == null) {
      return;
    }
    ConfigSection group = checks.section(name);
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

  private static ConfigSection legacyCheck(ConfigSection checks, String name) {
    ConfigSection exact = checks.section(name);
    if (exact != null) {
      return exact;
    }
    // Early configurations used interactionRaytrace and clickSpeedLimiter.
    for (String key : checks.keys()) {
      if (key.equalsIgnoreCase(name)) {
        return checks.section(key);
      }
    }
    return null;
  }

  private static boolean legacyCheckEnabled(ConfigSection section) {
    Object value = section == null ? null : section.get("enabled");
    return value instanceof Number ? ((Number) value).intValue() != 0 : Boolean.parseBoolean(String.valueOf(value));
  }

  private static void copySettings(ConfigSection source, ConfigSection target) {
    for (String key : source.keys()) {
      ConfigSection child = source.section(key);
      if (child == null) {
        target.set(key, source.get(key));
      } else {
        copySettings(child, target.createSection(key));
      }
    }
  }
}

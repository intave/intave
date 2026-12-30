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

import java.util.ArrayList;
import java.util.List;

public final class SimpleToAdvancedConfigConverter {
  private SimpleToAdvancedConfigConverter() {
  }

  public static ConfigSection convert(ConfigSection source) {
    CrystalOptimizerMigration.applyDefault(source);
    if (!source.contains("movement-mm") && source.contains("physics-mm")) {
      source.set("movement-mm", source.get("physics-mm"));
    }
    SimpleConfig simple = ConfigSchema.SIMPLE.read(source);
    ConfigSection target = ConfigSchema.ADVANCED.defaults();
    target.set("use-experimental-detections", simple.useExperimentalDetections());
    target.set("command.name", simple.commandName());
    target.set("layout.prefix", simple.prefix());
    target.set("layout.verbose", simple.verbose());
    target.set("layout.verbose-rtl", simple.verboseRtl());
    target.set("logging.file-log", simple.fileLog());
    target.set("check.cloud.token", simple.cloudToken());
    target.set("check.cloud.privacy-mode", simple.privacy());
    target.set("check.movement.mitigation", simple.movementMm());
    target.set("compatibility.crystal-optimizers", simple.crystalOptimizers());
    if (source.contains("timer-tolerance")) {
      target.set("check.timer.tolerance", source.get("timer-tolerance"));
    }
    // Older, partial configurations may omit punishments. Never introduce a ban on upgrade.
    expandCommands(target.section("check"), source.getStringList("kick-commands"), source.getStringList("ban-commands"));
    return target;
  }

  private static void expandCommands(ConfigSection section, List<String> kick, List<String> ban) {
    section.values(false).forEach((key, value) -> {
      if (value instanceof ConfigSection) {
        expandCommands((ConfigSection) value, kick, ban);
      } else if (value instanceof List) {
        List<?> entries = (List<?>) value;
        if (!entries.contains(Thresholds.KICK) && !entries.contains(Thresholds.BAN)) {
          return;
        }
        List<String> expanded = new ArrayList<>();
        for (String command : section.getStringList(key)) {
          if (Thresholds.KICK.equals(command)) {
            expanded.addAll(kick);
          } else if (Thresholds.BAN.equals(command)) {
            expanded.addAll(ban);
          } else {
            expanded.add(command);
          }
        }
        section.set(key, expanded);
      }
    });
  }
}

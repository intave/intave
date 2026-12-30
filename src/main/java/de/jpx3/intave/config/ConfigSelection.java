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

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

enum ConfigSelection {
  SIMPLE("this"),
  ADVANCED("adv"),
  ONLINE("on", "cloud", "cloud-based"),
  LEGACY("old");

  private final List<String> aliases;

  ConfigSelection(String... aliases) {
    this.aliases = Arrays.asList(aliases);
  }

  static ConfigSelection from(ConfigSection config) {
    String name = config.getString("config", "LEGACY").split("/", 2)[0].toLowerCase(Locale.ROOT);
    for (ConfigSelection selection : values()) {
      if (selection.name().equalsIgnoreCase(name) || selection.aliases.contains(name)) {
        return selection;
      }
    }
    throw new IllegalArgumentException("Invalid config type: " + name);
  }
}

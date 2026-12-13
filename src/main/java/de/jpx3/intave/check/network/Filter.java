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

package de.jpx3.intave.check.network;

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.CheckConfiguration.CheckSettings;
import de.jpx3.intave.check.network.filter.CommandFilter;
import de.jpx3.intave.check.network.filter.HealthFilter;
import de.jpx3.intave.check.network.filter.Log4JExploitFilter;
import de.jpx3.intave.check.network.filter.VanishFilter;

public final class Filter extends Check {
  public Filter(IntavePlugin plugin) {
    super("Filter", "filter");
    CheckSettings settings = configuration().settings();
    if (settings.boolBy("health")) {
      appendCheckPart(new HealthFilter(this));
    }
    if (plugin.settings().getBoolean("command.fix-tab-kicks")) {
      return;
    }
    if (settings.boolBy("vanish")) {
      appendCheckPart(new VanishFilter(this));
    }
    if (settings.boolBy("command", true)) {
      appendCheckPart(new CommandFilter(this, plugin.settings().getConfigurationSection("command.reroute")));
    }
    if (settings.boolBy("log4j", true)) {
      appendCheckPart(new Log4JExploitFilter(this));
    }
  }
}

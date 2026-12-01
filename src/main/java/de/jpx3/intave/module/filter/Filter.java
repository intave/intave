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

package de.jpx3.intave.module.filter;

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.check.EventProcessor;
import org.bukkit.configuration.ConfigurationSection;

public class Filter implements EventProcessor {
  private final boolean enabled;

  public Filter(String name) {
    this(name, IntavePlugin.singletonInstance().settings());
  }

  protected Filter(String name, ConfigurationSection settings) {
    this.enabled = settings.getBoolean("filter." + name);
  }

  protected boolean enabled() {
    return enabled;
  }
}

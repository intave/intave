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

import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;

import java.util.ArrayList;
import java.util.List;

public final class Filters extends Module {
  private final List<Filter> filters = new ArrayList<>();

  @Override
  public void enable() {
    filters.add(new HealthFilter(plugin));
    filters.add(new VanishFilter(plugin));
    filters.add(new CommandFilter(plugin));
    filters.add(new Log4JExploitFilter(plugin));
    filters.add(new EntityIdFilter());
    filters.removeIf(filter -> !filter.enabled());
    for (Filter filter : filters) {
      Modules.linker().bukkitEvents().registerEventsIn(filter);
      Modules.linker().packetPerfect().linkSubscriptionsIn(filter);
    }
  }

  @Override
  public void disable() {
    for (Filter filter : filters) {
      Modules.linker().packetPerfect().removeSubscriptionsOf(filter);
      Modules.linker().bukkitEvents().unregisterEventsIn(filter);
    }
    filters.clear();
  }
}

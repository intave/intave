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

package de.jpx3.intave.module;

import de.jpx3.intave.diagnostic.StartupTimings;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscriptionLinker;
import de.jpx3.intave.module.linker.packetperfect.PacketPerfectSubscriptionLinker;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

final class ModulePool {
  private final Map<Class<? extends Module>, Module> moduleClassMappings = new ConcurrentHashMap<>();

  public void loadModule(Module module) {
    moduleClassMappings.put(module.getClass(), module);
  }

  public Collection<Module> bootRequests(BootSegment bootSegment) {
    Collection<Module> requests = new ArrayList<>();
    for (Module module : moduleClassMappings.values()) {
      if (module.settings().readyForEnable(bootSegment)) {
        requests.add(module);
      }
    }
    return requests;
  }

  public void enableModule(Module module, StartupTimings timings) {
    // first enable the module, then link subscriptions
    module.enable();
    timings.record("module enable");
    if (module.settings().shouldLinkSubscriptions()) {
      BukkitEventSubscriptionLinker bukkitEventLinker = lookup(BukkitEventSubscriptionLinker.class);
      if (bukkitEventLinker != null) {
        bukkitEventLinker.registerEventsIn(module);
        timings.record("Bukkit listeners");
      }
      PacketPerfectSubscriptionLinker packetPerfectSubscriptionLinker = lookup(PacketPerfectSubscriptionLinker.class);
      if (packetPerfectSubscriptionLinker != null) {
        packetPerfectSubscriptionLinker.linkSubscriptionsIn(module);
        timings.record("packet listeners");
      }
    }
  }

  public void disableAll() {
    forEach(this::disableModule);
  }

  public void disableModule(Module module) {
    module.disable();
  }

  public void unloadAll() {
    moduleClassMappings.clear();
  }

  public void unloadModule(Module module) {
    moduleClassMappings.remove(module.getClass());
  }

  public <T extends Module> T lookup(Class<T> moduleClass) {
    //noinspection unchecked
    return (T) moduleClassMappings.get(moduleClass);
  }

  private void forEach(Consumer<? super Module> moduleConsumer) {
    moduleClassMappings.values().forEach(moduleConsumer);
  }
}

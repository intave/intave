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

package de.jpx3.intave.module.correction;

import de.jpx3.intave.module.event.CustomEvents;
import de.jpx3.intave.module.event.IntaveCorrectionEvent;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscriptionLinker;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredListener;

import java.lang.reflect.Proxy;
import java.util.function.Consumer;

public final class CorrectionListener implements Listener, AutoCloseable {
  private final RegisteredListener registration;

  public CorrectionListener(NativeFeedbackTestSupport modules, Consumer<IntaveCorrectionEvent> listener) {
    this(modules, EventPriority.NORMAL, false, listener);
  }

  CorrectionListener(NativeFeedbackTestSupport modules, EventPriority priority, boolean ignoreCancelled,
                     Consumer<IntaveCorrectionEvent> listener) {
    var events = new CustomEvents();
    events.enable();
    modules.register(events);
    modules.register(new BukkitEventSubscriptionLinker(null));
    var plugin = (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(), new Class<?>[]{Plugin.class},
      (proxy, method, args) -> method.getName().equals("isEnabled"));
    registration = new RegisteredListener(this, (ignored, event) -> {
      if (event instanceof IntaveCorrectionEvent correction) {
        listener.accept(correction);
      }
    }, priority, plugin, ignoreCancelled);
    IntaveCorrectionEvent.getHandlerList().register(registration);
  }

  @Override
  public void close() {
    IntaveCorrectionEvent.getHandlerList().unregister(registration);
  }
}

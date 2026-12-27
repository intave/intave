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

package de.jpx3.intave.module.linker.nayoro;

import ac.intave.samples.event.Event;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.access.IntaveInternalException;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.nayoro.PlayerContainer;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class NayoroEventSubscriptionLinker extends Module {
  private final IntavePlugin plugin;
  private int totalLoaded = 0;
  private long totalLoad = 0;
  private final Map<Class<? extends Event>, List<NayoroRegisteredListener>> eventListeners = new HashMap<>();

  public NayoroEventSubscriptionLinker(IntavePlugin plugin) {
    this.plugin = plugin;
  }

  public int totalLoaded() {
    return totalLoaded;
  }

  public long totalLoad() {
    return totalLoad;
  }

  public void registerEventsIn(NayoroEventSubscriber listener) {
    long start = System.nanoTime();
    Map<Class<? extends Event>, List<NayoroRegisteredListener>> classListMap = processLinking(listener);
    for (Map.Entry<Class<? extends Event>, List<NayoroRegisteredListener>> classListEntry : classListMap.entrySet()) {
      eventListeners.computeIfAbsent(classListEntry.getKey(), k -> new ArrayList<>()).addAll(classListEntry.getValue());
    }
    totalLoad += System.nanoTime() - start;
  }

  public void unregisterEventsIn(NayoroEventSubscriber eventProcessor) {
    for (Map.Entry<Class<? extends Event>, List<NayoroRegisteredListener>> classListEntry : eventListeners.entrySet()) {
      List<NayoroRegisteredListener> value = classListEntry.getValue();
      value.removeIf(listener -> listener.subscriber() == eventProcessor);
    }
  }

  public void fireEvent(PlayerContainer player, Event event) {
    List<NayoroRegisteredListener> listeners = eventListeners.get(event.getClass());
    if (listeners == null || listeners.isEmpty()) {
      return;
    }
    for (NayoroRegisteredListener executor : listeners) {
      executor.execute(player, event);
    }
  }

  private Map<Class<? extends Event>, List<NayoroRegisteredListener>> processLinking(NayoroEventSubscriber listener) {
    Map<Class<? extends Event>, List<NayoroRegisteredListener>> registrations = new HashMap<>();
    int found = 0;
    for (Method method : listener.getClass().getDeclaredMethods()) {
      if (!method.isAnnotationPresent(NayoroRelay.class) || method.getParameterCount() != 2) {
        continue;
      }
      Class<?>[] parameters = method.getParameterTypes();
      if (parameters[0] != PlayerContainer.class || !Event.class.isAssignableFrom(parameters[1])) {
        continue;
      }
      if (Modifier.isPrivate(method.getModifiers()) || Modifier.isStatic(method.getModifiers())) {
        throw new IntaveInternalException("Invalid linking for method " + method);
      }
      Class<? extends Event> eventClass = parameters[1].asSubclass(Event.class);
      NayoroRegisteredListener registration = new NayoroRegisteredListener(listener, method);
      registrations.computeIfAbsent(eventClass, key -> new ArrayList<>()).add(registration);
      found++;
    }
    totalLoaded += found;
    return registrations;
  }

  @Override
  public void disable() {
    eventListeners.clear();
  }
}

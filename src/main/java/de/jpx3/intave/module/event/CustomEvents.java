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

package de.jpx3.intave.module.event;

import ac.intave.access.event.EventAccess;
import de.jpx3.intave.accessbackend.AccessEventDispatcher;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class CustomEvents extends Module {
  private final Map<Class<? extends IntaveEvent>, EventPool<?>> eventAccess = new HashMap<>();
  private final AccessEventDispatcher dispatcher = new AccessEventDispatcher();
  private final AccessEventBridge bridge = new AccessEventBridge(dispatcher);

  @Override
  public void enable() {
    setupClass(IntaveViolationEvent.class, IntaveViolationEvent::empty);
    setupClass(IntaveCommandExecutionEvent.class, IntaveCommandExecutionEvent::empty);

    setupClass(IntaveCreateEmulatedEntityEvent.class, IntaveCreateEmulatedEntityEvent::empty);

    setupClass(AsyncIntaveBlockBreakPermissionEvent.class, AsyncIntaveBlockBreakPermissionEvent::empty);
    setupClass(AsyncIntaveBlockPlacePermissionEvent.class, AsyncIntaveBlockPlacePermissionEvent::empty);
    setupClass(AsyncIntaveInteractionPermissionEvent.class, AsyncIntaveInteractionPermissionEvent::empty);
    setupClass(AsyncIntaveBukkitActionPermissionEvent.class, AsyncIntaveBukkitActionPermissionEvent::empty);
  }

  @Override
  public void disable() {
    dispatcher.clear();
  }

  public EventAccess events() {
    return dispatcher;
  }

  public boolean hasCorrectionListeners() {
    return IntaveCorrectionEvent.getHandlerList().getRegisteredListeners().length != 0
      || dispatcher.hasListeners(ac.intave.access.event.IntaveCorrectionEvent.class);
  }

  private <T extends IntaveEvent> void setupClass(Class<T> eventClass, Supplier<T> initializer) {
    eventAccess.put(eventClass, new EventPool<>(initializer));
  }

  public <T extends IntaveEvent> T invokeEvent(Class<T> eventClass, Consumer<T> applier) {
    @SuppressWarnings("unchecked")
    EventPool<T> pool = (EventPool<T>) eventAccess.get(eventClass);
    if (pool == null) {
      throw new IllegalStateException("Unknown event class " + eventClass.getName());
    }
    T event = pool.acquire();
    try {
      applier.accept(event);
      return invokeEvent(event);
    } finally {
      pool.release(event);
    }
  }

  public <T extends IntaveEvent> T invokeEvent(T eventInstance) {
    try {
      if (eventInstance.getHandlers().getRegisteredListeners().length != 0) {
        Modules.linker().bukkitEvents().fireEvent(eventInstance);
      }
      bridge.fire(eventInstance);
      return eventInstance;
    } finally {
      eventInstance.referenceInvalidate();
    }
  }

  private static final class EventPool<T extends IntaveEvent> {
    private final ThreadLocal<T> available = new ThreadLocal<>();
    private final Supplier<T> initializer;

    private EventPool(Supplier<T> initializer) {
      this.initializer = initializer;
    }

    // A listener can raise the same event recursively before the caller reads the outer result.
    private T acquire() {
      T event = available.get();
      if (event == null) {
        return initializer.get();
      }
      available.set(null);
      return event;
    }

    private void release(T event) {
      available.set(event);
    }
  }
}

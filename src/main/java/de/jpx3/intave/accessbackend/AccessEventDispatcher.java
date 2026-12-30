package de.jpx3.intave.accessbackend;

import ac.intave.access.event.Cancellable;
import ac.intave.access.event.EventAccess;
import ac.intave.access.event.EventHandler;
import ac.intave.access.event.EventPriority;
import ac.intave.access.event.IntaveEvent;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.module.Module;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class AccessEventDispatcher extends Module implements EventAccess {
  private static final MethodType HANDLER_TYPE = MethodType.methodType(void.class, IntaveEvent.class);
  private volatile Handlers handlers = new Handlers(new Handler[0]);

  @Override
  public synchronized void register(Object listener) {
    Objects.requireNonNull(listener, "listener");
    for (Handler handler : handlers.all) {
      if (handler.listener == listener) {
        return;
      }
    }

    Class<?> type = listener.getClass();
    Set<Method> methods = new LinkedHashSet<>(Arrays.asList(type.getDeclaredMethods()));
    methods.addAll(Arrays.asList(type.getMethods()));
    List<Handler> updated = new ArrayList<>(Arrays.asList(handlers.all));
    for (Method method : methods) {
      EventHandler annotation = method.getAnnotation(EventHandler.class);
      if (annotation == null || method.isBridge() || method.isSynthetic()) {
        continue;
      }
      if (Modifier.isStatic(method.getModifiers()) || method.getReturnType() != void.class
        || method.getParameterCount() != 1 || !IntaveEvent.class.isAssignableFrom(method.getParameterTypes()[0])) {
        throw new IllegalArgumentException("Expected a non-static void handler taking one IntaveEvent: " + method);
      }
      updated.add(new Handler(listener, method, annotation));
    }
    if (updated.size() == handlers.all.length) {
      throw new IllegalArgumentException("No @EventHandler methods on " + type.getName());
    }
    updated.sort(Comparator.comparing(handler -> handler.priority));
    handlers = new Handlers(updated.toArray(new Handler[0]));
  }

  @Override
  public synchronized void unregister(Object listener) {
    handlers = new Handlers(Arrays.stream(handlers.all)
      .filter(handler -> handler.listener != listener)
      .toArray(Handler[]::new));
  }

  @Override
  public synchronized void disable() {
    handlers = new Handlers(new Handler[0]);
  }

  public boolean hasListeners(Class<? extends IntaveEvent> type) {
    return handlers.forType(type).length != 0;
  }

  public void fire(IntaveEvent event) {
    for (Handler handler : handlers.forType(event.getClass())) {
      if (handler.ignoreCancelled && event instanceof Cancellable && ((Cancellable) event).isCancelled()) {
        continue;
      }
      try {
        handler.handle.invokeExact(event);
      } catch (Error error) {
        throw error;
      } catch (Throwable failure) {
        IntaveLogger.report("Failed to invoke " + handler.method, failure);
      }
    }
  }

  // Each registration change publishes a fresh snapshot, including its per-event dispatch lists.
  private static final class Handlers {
    private final Handler[] all;
    private final Map<Class<?>, Handler[]> byType = new ConcurrentHashMap<>();

    private Handlers(Handler[] all) {
      this.all = all;
    }

    private Handler[] forType(Class<?> type) {
      if (all.length == 0) {
        return all;
      }
      return byType.computeIfAbsent(type, key -> Arrays.stream(all)
        .filter(handler -> handler.eventType.isAssignableFrom(key))
        .toArray(Handler[]::new));
    }
  }

  private static final class Handler {
    private final Object listener;
    private final Method method;
    private final MethodHandle handle;
    private final Class<?> eventType;
    private final EventPriority priority;
    private final boolean ignoreCancelled;

    private Handler(Object listener, Method method, EventHandler annotation) {
      this.listener = listener;
      this.method = method;
      this.eventType = method.getParameterTypes()[0];
      this.priority = annotation.priority();
      this.ignoreCancelled = annotation.ignoreCancelled();
      try {
        method.setAccessible(true);
        this.handle = MethodHandles.lookup().unreflect(method).bindTo(listener).asType(HANDLER_TYPE);
      } catch (IllegalAccessException failure) {
        throw new IllegalArgumentException("Cannot access " + method, failure);
      }
    }
  }
}

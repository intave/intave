package de.jpx3.intave.module.linker.bukkit;

import de.jpx3.intave.IntavePlugin;
import ac.intave.access.IntaveInternalException;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.linker.OneForAll;
import de.jpx3.intave.module.linker.SubscriptionInstanceProvider;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.RegisteredListener;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class BukkitEventSubscriptionLinker extends Module {
  private final IntavePlugin plugin;
  private final Map<Class<? extends Event>, HandlerList> handlerLists = new ConcurrentHashMap<>();
  private int totalLoaded = 0;
  private long totalLoad = 0;

  public BukkitEventSubscriptionLinker(IntavePlugin plugin) {
    this.plugin = plugin;
  }

  public int totalLoaded() {
    return totalLoaded;
  }

  public long totalLoad() {
    return totalLoad;
  }

  public void registerEventsIn(BukkitEventSubscriber listener) {
    long start = System.nanoTime();
    processLinking(resolveFrom(listener))
      .forEach((type, listeners) -> handlerLists.computeIfAbsent(type, this::eventListenersOf).registerAll(listeners));
    totalLoad += System.nanoTime() - start;
  }

  private SubscriptionInstanceProvider<? super Event, ?, ? extends BukkitEventSubscriber> resolveFrom(
    BukkitEventSubscriber listener
  ) {
    if (listener instanceof PlayerBukkitEventSubscriber) {
      PlayerBukkitEventSubscriber playerListener = (PlayerBukkitEventSubscriber) listener;
      return new OneBukkitEventForOne<>(playerListener::bukkitSubscriberFor);
    } else {
      return new OneForAll<>(listener);
    }
  }

  public void unregisterEventsIn(BukkitEventSubscriber listener) {
    HandlerList.unregisterAll(listener);
  }

  private Map<Class<? extends Event>, Set<RegisteredListener>> processLinking(
    SubscriptionInstanceProvider<? super Event, ?, ? extends BukkitEventSubscriber> listener
  ) {
    Map<Class<? extends Event>, Set<RegisteredListener>> registrations = new HashMap<>();
    int found = 0;
    for (Method method : listener.type().getDeclaredMethods()) {
      BukkitEventSubscription subscription = method.getAnnotation(BukkitEventSubscription.class);
      if (subscription == null || method.getParameterCount() != 1) {
        continue;
      }
      Class<?> parameter = method.getParameterTypes()[0];
      if (!Event.class.isAssignableFrom(parameter)) {
        continue;
      }
      if (Modifier.isPrivate(method.getModifiers()) || Modifier.isStatic(method.getModifiers())) {
        throw new IntaveInternalException("Invalid linking for method " + method);
      }
      Class<? extends Event> eventClass = parameter.asSubclass(Event.class);
      IntaveRegisteredListener registration = new IntaveRegisteredListener(plugin, listener, method, eventClass, subscription);
      registration.initialize();
      registrations.computeIfAbsent(eventClass, key -> new HashSet<>()).add(registration);
      found++;
    }
    totalLoaded += found;
    return registrations;
  }

  @Override
  public void disable() {
    HandlerList.unregisterAll(plugin);
    handlerLists.clear();
  }

  private HandlerList eventListenersOf(Class<? extends Event> eventClass) {
    try {
      Method method = handlerListMethod(eventClass);
      method.setAccessible(true);
      return (HandlerList) method.invoke(null);
    } catch (Exception exception) {
      throw new IllegalPluginAccessException(exception.toString());
    }
  }

  private Method handlerListMethod(Class<? extends Event> clazz) {
    try {
      return clazz.getDeclaredMethod("getHandlerList");
    } catch (NoSuchMethodException exception) {
      if (clazz.getSuperclass() != null && !clazz.getSuperclass().equals(Event.class) && Event.class.isAssignableFrom(clazz.getSuperclass())) {
        return handlerListMethod(clazz.getSuperclass().asSubclass(Event.class));
      } else {
        throw new IllegalPluginAccessException("Unable to find handler list for event " + clazz.getName() + ". Static getHandlerList method required!");
      }
    }
  }
}

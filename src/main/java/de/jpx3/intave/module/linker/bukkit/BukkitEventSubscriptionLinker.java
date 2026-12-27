package de.jpx3.intave.module.linker.bukkit;

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.access.IntaveInternalException;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.linker.OneForAll;
import de.jpx3.intave.module.linker.SubscriptionInstanceProvider;
import org.bukkit.event.Event;
import org.bukkit.event.EventException;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.AuthorNagException;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.RegisteredListener;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class BukkitEventSubscriptionLinker extends Module {
  private final IntavePlugin plugin;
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
      .forEach((key, value) -> eventListenersOf(key).registerAll(value));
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

  public void fireEvent(Event event) {
    for (RegisteredListener registration : event.getHandlers().getRegisteredListeners()) {
      if (registration.getPlugin().isEnabled()) {
        try {
          registration.callEvent(event);
        } catch (AuthorNagException | EventException exception) {
          IntaveLogger.report("Failed to dispatch Bukkit event " + event.getEventName(), exception);
        }
      }
    }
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
  }

  private HandlerList eventListenersOf(Class<? extends Event> eventClass) {
    try {
      String handlerList = "getHandlerList";
      Method method = registrationClassOf(eventClass).getDeclaredMethod(handlerList);
      method.setAccessible(true);
      return (HandlerList) method.invoke(null);
    } catch (Exception exception) {
      throw new IllegalPluginAccessException(exception.toString());
    }
  }

  private Class<? extends Event> registrationClassOf(Class<? extends Event> clazz) {
    try {
      String handlerList = "getHandlerList";
      clazz.getDeclaredMethod(handlerList);
      return clazz;
    } catch (NoSuchMethodException var2) {
      if (clazz.getSuperclass() != null && !clazz.getSuperclass().equals(Event.class) && Event.class.isAssignableFrom(clazz.getSuperclass())) {
        return this.registrationClassOf(clazz.getSuperclass().asSubclass(Event.class));
      } else {
        throw new IllegalPluginAccessException("Unable to find handler list for event " + clazz.getName() + ". Static getHandlerList method required!");
      }
    }
  }
}

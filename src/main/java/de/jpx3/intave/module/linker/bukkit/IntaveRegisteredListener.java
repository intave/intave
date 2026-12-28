package de.jpx3.intave.module.linker.bukkit;

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.IntavePlugin;
import ac.intave.access.IntaveInternalException;
import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.EventProcessor;
import de.jpx3.intave.diagnostic.timings.Timing;
import de.jpx3.intave.diagnostic.timings.Timings;
import de.jpx3.intave.module.linker.SubscriptionInstanceProvider;
import org.bukkit.Bukkit;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventException;
import org.bukkit.plugin.RegisteredListener;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;

public final class IntaveRegisteredListener extends RegisteredListener {
  private static final MethodType HANDLER_TYPE = MethodType.methodType(void.class, BukkitEventSubscriber.class, Event.class);
  private final MethodHandle handler;
  private final SubscriptionInstanceProvider<? super Event, ?, ? extends BukkitEventSubscriber> listenerProvider;
  private final Class<? extends Event> eventClass;
  private Timing timing;
  private boolean checkIfCancelled;

  public IntaveRegisteredListener(
    IntavePlugin plugin,
    SubscriptionInstanceProvider<? super Event, ?, ? extends BukkitEventSubscriber> listenerProvider,
    Method method,
    Class<? extends Event> eventClass,
    BukkitEventSubscription eventHandler
  ) {
    super(listenerProvider.fallback(), null, eventHandler.priority(), plugin, true/*eventHandler.ignoreCancelled()*/);
    this.eventClass = eventClass;
    this.listenerProvider = listenerProvider;
    try {
      method.setAccessible(true);
      // The provider selects the receiving instance for each player at dispatch time.
      this.handler = MethodHandles.lookup().unreflect(method).asType(HANDLER_TYPE);
    } catch (IllegalAccessException exception) {
      throw new IntaveInternalException("Failed to link Bukkit handler " + method, exception);
    }
  }

  public void initialize() {
    checkIfCancelled = !isIgnoringCancelled() && Cancellable.class.isAssignableFrom(eventClass);
  }

  @Override
  public void callEvent(Event event) throws EventException {
    BukkitEventSubscriber eventSubscriber = listenerProvider.fallback();
    if (eventSubscriber instanceof EventProcessor && !((EventProcessor) eventSubscriber).shouldProcessEvents() ||
      !eventClass.isAssignableFrom(event.getClass()) ||
      checkIfCancelled && ((Cancellable) event).isCancelled()
    ) {
      return;
    }
    boolean asynchronous = !Bukkit.isPrimaryThread();
    if (!asynchronous) {
      Timings.EXE_SERVER.start();
      if (timing == null) {
        timing = Timings.eventTimingOf(event);
      }
      timing.start();
    }
    try {
      listenerProvider.apply(event, listener -> invoke(listener, event));
    } finally {
      if (!asynchronous) {
        Timings.EXE_SERVER.stop();
        timing.stop();
      }
    }
  }

  private void invoke(BukkitEventSubscriber listener, Event event) {
    long start = IntaveControl.USE_TIMINGS ? System.nanoTime() : 0;
    try {
      handler.invokeExact(listener, event);
    } catch (Error error) {
      throw error;
    } catch (Throwable failure) {
      IntaveLogger.report("Failed to handle Bukkit event " + event.getEventName(), failure);
    } finally {
      if (IntaveControl.USE_TIMINGS) {
        Check.recordExecution(listener, System.nanoTime() - start);
      }
    }
  }
}

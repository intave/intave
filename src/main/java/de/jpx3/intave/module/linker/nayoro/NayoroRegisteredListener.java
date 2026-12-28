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
import ac.intave.access.IntaveInternalException;
import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.EventProcessor;
import de.jpx3.intave.module.nayoro.PlayerContainer;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;

public final class NayoroRegisteredListener {
  private static final MethodType HANDLER_TYPE = MethodType.methodType(void.class, PlayerContainer.class, Event.class);
  private final NayoroEventSubscriber subscriber;
  private final MethodHandle handler;

  public NayoroRegisteredListener(NayoroEventSubscriber subscriber, Method method) {
    this.subscriber = subscriber;
    try {
      method.setAccessible(true);
      this.handler = MethodHandles.lookup().unreflect(method).bindTo(subscriber).asType(HANDLER_TYPE);
    } catch (IllegalAccessException exception) {
      throw new IntaveInternalException("Failed to link Nayoro handler " + method, exception);
    }
  }

  public void execute(PlayerContainer player, Event event) {
    if (subscriber instanceof EventProcessor && !((EventProcessor) subscriber).shouldProcessEvents()) {
      return;
    }
    long start = IntaveControl.USE_TIMINGS ? System.nanoTime() : 0;
    try {
      handler.invokeExact(player, event);
    } catch (RuntimeException | Error failure) {
      throw failure;
    } catch (Throwable failure) {
      throw new IntaveInternalException("Failed to handle Nayoro event " + event.getClass().getName(), failure);
    } finally {
      if (IntaveControl.USE_TIMINGS) {
        Check.recordExecution(subscriber, System.nanoTime() - start);
      }
    }
  }

  public NayoroEventSubscriber subscriber() {
    return subscriber;
  }
}

package de.jpx3.intave.accessbackend;

import ac.intave.access.event.EventHandler;
import ac.intave.access.event.EventPriority;
import ac.intave.access.event.IntaveCommandExecutionEvent;
import ac.intave.access.event.IntaveCreateEmulatedEntityEvent;
import ac.intave.access.event.IntaveEvent;
import ac.intave.access.event.IntaveViolationEvent;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

final class AccessEventDispatcherTest {
  private final AccessEventDispatcher events = new AccessEventDispatcher();
  private final IntaveViolationEvent violation = new IntaveViolationEvent(UUID.randomUUID(), "timer", "test", "", 0, 1);
  private final List<String> calls = new ArrayList<>();

  @Test
  void ordersPrivateAndInheritedHandlersAndChecksCancellationAtEachStep() {
    class Parent {
      @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
      public void monitor(IntaveEvent event) {
        calls.add("monitor");
      }
    }
    var listener = new Parent() {
      @EventHandler(priority = EventPriority.LOWEST)
      private void interrupt(IntaveViolationEvent event) {
        calls.add("interrupt");
        event.suggestReaction(IntaveViolationEvent.Reaction.INTERRUPT);
      }

      @EventHandler(ignoreCancelled = true)
      void skipped(IntaveViolationEvent event) {
        calls.add("skipped");
      }

      @EventHandler(priority = EventPriority.HIGHEST)
      void restore(IntaveViolationEvent event) {
        calls.add("restore");
        event.setCancelled(false);
      }

      @EventHandler
      void unrelated(IntaveCommandExecutionEvent event) {
        calls.add("command");
      }
    };
    events.register(listener);
    events.register(listener);
    events.fire(violation);
    assertEquals(List.of("interrupt", "restore", "monitor"), calls);
    events.unregister(listener);
    assertFalse(events.hasListeners(IntaveViolationEvent.class));
  }

  @Test
  void nestedCommandsKeepTheirOwnDecisions() {
    var id = UUID.randomUUID();
    var outer = new IntaveCommandExecutionEvent(id, "outer", "movement", "", "", 1, false);
    var inner = new IntaveCommandExecutionEvent(id, "inner", "timer", "", "", 3, true);
    events.register(new Object() {
      @EventHandler
      void onCommand(IntaveCommandExecutionEvent event) {
        if (event == outer) {
          events.fire(inner);
          event.setCommand("replacement");
        } else {
          event.setCancelled(true);
        }
      }
    });
    events.fire(outer);
    assertFalse(outer.isCancelled());
    assertEquals("replacement", outer.command());
    assertTrue(inner.isCancelled());
    assertEquals("inner", inner.command());
  }

  @Test
  void ignoreCancelledStillDeliversNonCancellableEvents() {
    var id = UUID.randomUUID();
    events.register(new Object() {
      @EventHandler(ignoreCancelled = true)
      void onEntity(IntaveCreateEmulatedEntityEvent event) {
        assertEquals(id, event.observerId());
        calls.add("entity " + event.reservedEntityId());
      }
    });
    events.fire(new IntaveCreateEmulatedEntityEvent(id, 123));
    assertEquals(List.of("entity 123"), calls);
  }

  @Test
  void invalidRegistrationLeavesNoPartialHandlers() {
    assertThrows(IllegalArgumentException.class, () -> events.register(new Object()));
    assertThrows(IllegalArgumentException.class, () -> events.register(new Object() {
      @EventHandler
      void valid(IntaveEvent event) {
      }

      @EventHandler
      void invalid(String message) {
      }
    }));
    assertFalse(events.hasListeners(IntaveViolationEvent.class));
  }

  @Test
  void failedHandlerAndListenerRemovalDoNotInterruptTheCurrentDispatch() {
    var later = new Object() {
      @EventHandler
      void onViolation(IntaveViolationEvent event) {
        calls.add("later");
      }
    };
    events.register(new Object() {
      @EventHandler
      void onViolation(IntaveViolationEvent event) {
        calls.add("first");
        events.unregister(later);
        events.unregister(this);
        throw new IllegalStateException("test listener failure");
      }
    });
    events.register(later);
    events.fire(violation);
    events.fire(violation);
    assertEquals(List.of("first", "later"), calls);
  }
}

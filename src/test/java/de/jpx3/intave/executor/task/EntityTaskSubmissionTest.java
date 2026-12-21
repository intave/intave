package de.jpx3.intave.executor.task;

import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class EntityTaskSubmissionTest {
  private final AtomicBoolean enabled = new AtomicBoolean(true);
  private final Plugin plugin = (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(),
    new Class<?>[]{Plugin.class}, (proxy, method, args) -> method.getName().equals("isEnabled") && enabled.get());

  @Test
  void disabledPluginDoesNotSubmitMoreEntityWork() {
    AtomicInteger submissions = new AtomicInteger();
    Tasks.submitWhileEnabled(plugin, submissions::incrementAndGet);
    enabled.set(false);
    Tasks.submitWhileEnabled(plugin, submissions::incrementAndGet);
    assertEquals(1, submissions.get());
  }

  @Test
  void disableDuringSubmissionDoesNotFailAnInFlightFlush() {
    Tasks.submitWhileEnabled(plugin, () -> {
      enabled.set(false);
      // Folia checks again when accepting the task on the entity scheduler.
      if (!plugin.isEnabled()) throw new IllegalPluginAccessException("Plugin disabled");
    });
  }

  @Test
  void genuineFailuresStillPropagate() {
    IllegalPluginAccessException failure = new IllegalPluginAccessException("Other access failure");
    assertSame(failure, assertThrows(IllegalPluginAccessException.class,
      () -> Tasks.submitWhileEnabled(plugin, () -> { throw failure; })));
    assertThrows(IllegalStateException.class, () -> Tasks.submitWhileEnabled(plugin, () -> {
      enabled.set(false);
      throw new IllegalStateException("Unrelated failure");
    }));
  }
}

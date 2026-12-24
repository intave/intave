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

package de.jpx3.intave.executor;

import net.bytebuddy.ByteBuddy;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.concurrent.ThreadFactory;

import static org.junit.jupiter.api.Assertions.assertTrue;

class IntaveThreadFactoryTest {
  @Test
  void printsBothStackTracesWhenLoggerCannotBeLoaded() throws Exception {
    // Load the factory in isolation so its handler cannot resolve IntaveLogger.
    var isolated = new ByteBuddy().redefine(IntaveThreadFactory.class).make().load(null).getLoaded();
    var factory = (ThreadFactory) isolated.getMethod("ofLowestPriority").invoke(null);
    Thread thread = factory.newThread(() -> {
      throw new IllegalStateException("task failed");
    });

    var output = new ByteArrayOutputStream();
    var previous = System.err;
    try (var captured = new PrintStream(output)) {
      System.setErr(captured);
      thread.start();
      thread.join();
    } finally {
      System.setErr(previous);
    }

    String traces = output.toString();
    assertTrue(traces.contains("java.lang.IllegalStateException: task failed"), traces);
    assertTrue(traces.contains("\tat " + getClass().getName() + "."), traces);
    assertTrue(traces.contains("java.lang.NoClassDefFoundError"), traces);
    assertTrue(traces.contains("\tat " + IntaveThreadFactory.class.getName() + "."), traces);
  }
}

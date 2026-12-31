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

package de.jpx3.intave.diagnostic;

import de.jpx3.intave.IntaveLogger;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.StringJoiner;
import java.util.concurrent.TimeUnit;

public final class StartupTimings {
  private static final boolean ENABLED = Boolean.getBoolean("intave.startup.timings");

  private final Map<String, Long> steps = ENABLED ? new LinkedHashMap<>() : null;
  private final long start = System.nanoTime();
  private long previous = start;

  public void record(String step) {
    if (ENABLED) {
      long now = System.nanoTime();
      steps.merge(step, now - previous, Long::sum);
      previous = now;
    }
  }

  public void report(IntaveLogger logger, String phase) {
    if (ENABLED) {
      // Completed steps may be reported later on the server thread.
      long end = steps.isEmpty() ? System.nanoTime() : previous;
      StringJoiner details = new StringJoiner(", ", " (", ")").setEmptyValue("");
      steps.forEach((name, nanos) -> details.add(name + " " + TimeUnit.NANOSECONDS.toMillis(nanos) + " ms"));
      report(logger, phase, end - start, details.toString());
    }
  }

  public static void report(IntaveLogger logger, String phase, long nanos) {
    report(logger, phase, nanos, "");
  }

  private static void report(IntaveLogger logger, String phase, long nanos, String details) {
    if (ENABLED) {
      logger.info("Startup " + phase + " took " + TimeUnit.NANOSECONDS.toMillis(nanos) + " ms" + details);
    }
  }
}

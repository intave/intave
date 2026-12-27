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

import de.jpx3.intave.IntaveLogger;

import java.util.ArrayDeque;
import java.util.Deque;

public final class StartupTasks {
  private static final Deque<Runnable> tasks = new ArrayDeque<>();

  private static boolean done = false;

  private StartupTasks() {
    throw new UnsupportedOperationException("Initialization of helper class");
  }

  public static void add(Runnable runnable) {
    if (done) {
      throw new IllegalStateException("Startup tasks already ran");
    }
    if (runnable == null) {
      throw new NullPointerException("Null shutdown task");
    }
    tasks.offerLast(runnable);
  }

  public static void addBeforeAll(Runnable runnable) {
    if (done) {
      throw new IllegalStateException("Startup tasks already ran");
    }
    if (runnable == null) {
      throw new NullPointerException("Null shutdown task");
    }
    tasks.offerFirst(runnable);
  }

  public static void runAll() {
    for (Runnable task : tasks) {
      try {
        task.run();
      } catch (Exception exception) {
        IntaveLogger.report("Startup task " + task + " failed to complete", exception);
      }
    }
    done = true;
  }
}

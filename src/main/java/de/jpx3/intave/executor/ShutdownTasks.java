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
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

public final class ShutdownTasks {
  private static final Deque<Runnable> tasks = new ArrayDeque<>();
  private static boolean done = false;

  private ShutdownTasks() {
    throw new UnsupportedOperationException("Initialization of helper class");
  }

  public static void add(Runnable runnable) {
    if (runnable == null) {
      throw new NullPointerException("Null shutdown task");
    }
    synchronized (tasks) {
      // late registrations would never run again, ignore them with a warning
      if (done) {
        System.out.println("[Intave] shutdown task added after shutdown, ignoring " + runnable);
        return;
      }
      tasks.offerLast(runnable);
    }
  }

  public static void addBeforeAll(Runnable runnable) {
    if (runnable == null) {
      throw new NullPointerException("Null shutdown task");
    }
    synchronized (tasks) {
      // late registrations would never run again, ignore them with a warning
      if (done) {
        System.out.println("[Intave] shutdown task added after shutdown, ignoring " + runnable);
        return;
      }
      tasks.offerFirst(runnable);
    }
  }

  // drops stale state from a previous lifecycle in the same classloader
  public static void reset() {
    synchronized (tasks) {
      tasks.clear();
      done = false;
    }
  }

  public static void runAll() {
    List<Runnable> pending;
    synchronized (tasks) {
      // mark done before draining so a second pass is a no-op
      if (done) {
        return;
      }
      done = true;
      pending = new ArrayList<>(tasks);
      tasks.clear();
    }
    for (Runnable task : pending) {
      try {
        task.run();
      } catch (Throwable throwable) {
        // one failing task must not cancel the remaining shutdown tasks
        IntaveLogger.report("Shutdown task " + task + " failed to complete", throwable);
      }
    }
  }
}

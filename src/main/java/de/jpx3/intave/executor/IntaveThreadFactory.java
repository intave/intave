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

import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

public final class IntaveThreadFactory implements ThreadFactory {
  private static final AtomicInteger poolNumber = new AtomicInteger(1);
  private static final ThreadGroup intaveThreadGroup = new ThreadGroup("intave");
  private final AtomicInteger threadNumber = new AtomicInteger(1);

  private final int currentPoolNumber;
  private final int defaultPriority;

  private IntaveThreadFactory(int defaultPriority) {
    this.currentPoolNumber = poolNumber.getAndIncrement();
    this.defaultPriority = defaultPriority;
  }

  public Thread newThread(Runnable runnable) {
    Thread thread = new Thread(intaveThreadGroup, wrapTask(runnable), newThreadName(), 0);
    thread.setDaemon(false);
    thread.setPriority(defaultPriority);
    thread.setUncaughtExceptionHandler((failedThread, exception) -> {
      try {
        IntaveLogger.logger().error("Uncaught exception in thread " + failedThread.getName(), exception);
      } catch (Throwable loggingFailure) {
        exception.printStackTrace(System.err);
        loggingFailure.printStackTrace(System.err);
      }
    });
    return thread;
  }

  private String newThreadName() {
    return "Intave";
  }

  private Runnable wrapTask(Runnable runnable) {
    return runnable;
  }

  public static IntaveThreadFactory ofHighestPriority() {
    return ofPriority(Thread.MAX_PRIORITY);
  }

  public static IntaveThreadFactory ofLowestPriority() {
    return ofPriority(Thread.MIN_PRIORITY);
  }

  public static IntaveThreadFactory ofPriority(int threadPriority) {
    return new IntaveThreadFactory(threadPriority);
  }
}

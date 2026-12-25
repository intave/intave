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

package de.jpx3.intave.cloud.exception;

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.cloud.Cloud;

/** Only structured diagnostics belong here. Local log messages can contain connection details. */
public final class ExceptionContext {
  public static final ExceptionContext DEFAULT = new ExceptionContext("");
  public static final ExceptionContext SIMULATED = new ExceptionContext("");
  private static final int MAX_REPORTERS = 3;
  private static final int MAX_SYMBOL_LENGTH = 768;

  private final String operation;

  private ExceptionContext(String operation) {
    this.operation = operation;
  }

  public static ExceptionContext cloudWrite(boolean active, boolean writable) {
    return new ExceptionContext("[Intave cloud write] active=" + active + " writable=" + writable + "\n");
  }

  String prefix(Throwable failure) {
    try {
      for (StackTraceElement frame : failure.getStackTrace()) {
        if (frame.getClassName().startsWith("de.jpx3.intave.")) {
          return operation;
        }
      }
    } catch (RuntimeException ignored) {
      // A custom getStackTrace() can fail even when printStackTrace() succeeds.
      return operation;
    }

    // A cached JVM exception or an asynchronous failure can lack plugin frames.
    // Keep the reporting path separate from the throwable's own stack and causes.
    StringBuilder prefix = new StringBuilder(operation);
    int reporters = 0;
    for (StackTraceElement frame : new Throwable().getStackTrace()) {
      String owner = frame.getClassName();
      if (!owner.startsWith("de.jpx3.intave.") || owner.contains("/")
        || owner.length() + 1 + frame.getMethodName().length() > MAX_SYMBOL_LENGTH
        || owner.equals(ExceptionContext.class.getName())
        || owner.equals(ExceptionCollector.class.getName()) || owner.equals(IntaveLogger.class.getName())
        || (owner.equals(Cloud.class.getName()) && frame.getMethodName().equals("collectException"))) {
        continue;
      }
      prefix.append("[Intave reporter] ").append(owner).append('.').append(frame.getMethodName())
        .append(':').append(frame.getLineNumber()).append('\n');
      if (++reporters == MAX_REPORTERS) {
        break;
      }
    }
    return prefix.toString();
  }
}

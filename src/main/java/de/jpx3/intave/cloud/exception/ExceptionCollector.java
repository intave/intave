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

import ac.intave.cloud.protocol.packets.ServerboundExceptionReport;
import com.google.common.base.Throwables;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ExceptionCollector {
  private static final int MAX_REPORTS = 128;
  private static final int MAX_MESSAGE_LENGTH = 4096;
  private static final int MAX_TRACE_LENGTH = 32768;

  private final Map<List<String>, ServerboundExceptionReport> pending = new LinkedHashMap<>();

  public boolean collect(Throwable failure, long timestamp) {
    return collect(failure, timestamp, ExceptionContext.DEFAULT);
  }

  public boolean collect(Throwable failure, long timestamp, ExceptionContext context) {
    // Snapshot the failure without retaining the throwable or its cause chain across reconnects.
    String type = failure.getClass().getName();
    String message;
    String trace;
    try {
      message = limit(failure.getMessage(), MAX_MESSAGE_LENGTH);
      trace = Throwables.getStackTraceAsString(failure);
    } catch (RuntimeException ignored) {
      // Custom throwable formatters must not interrupt local logging.
      return false;
    }
    String prefix = context.prefix(failure);
    trace = limit(prefix.isEmpty() ? trace : prefix + trace, MAX_TRACE_LENGTH);
    List<String> key = Arrays.asList(type, message, trace);
    synchronized (pending) {
      ServerboundExceptionReport previous = pending.get(key);
      ServerboundExceptionReport report;
      if (previous == null) {
        if (pending.size() >= MAX_REPORTS) {
          return false;
        }
        report = new ServerboundExceptionReport(type, message, trace, 1, timestamp, timestamp);
      } else {
        int count = previous.count() == Integer.MAX_VALUE ? Integer.MAX_VALUE : previous.count() + 1;
        report = new ServerboundExceptionReport(
          previous.exceptionClass(), previous.message(), previous.stackTrace(), count,
          Math.min(previous.firstOccurrence(), timestamp), Math.max(previous.lastOccurrence(), timestamp)
        );
      }
      if (context == ExceptionContext.SIMULATED || (previous != null && previous.flushImmediately())) {
        report.markSimulated();
      }
      pending.put(key, report);
      return true;
    }
  }

  public boolean isEmpty() {
    synchronized (pending) {
      return pending.isEmpty();
    }
  }

  public List<ServerboundExceptionReport> drain() {
    synchronized (pending) {
      List<ServerboundExceptionReport> reports = new ArrayList<>(pending.values());
      pending.clear();
      return reports;
    }
  }

  public List<ServerboundExceptionReport> drainImmediate() {
    synchronized (pending) {
      List<ServerboundExceptionReport> reports = new ArrayList<>();
      Iterator<ServerboundExceptionReport> iterator = pending.values().iterator();
      while (iterator.hasNext()) {
        ServerboundExceptionReport report = iterator.next();
        if (report.flushImmediately()) {
          reports.add(report);
          iterator.remove();
        }
      }
      return reports;
    }
  }

  private static String limit(String value, int length) {
    return value == null || value.length() <= length ? value : value.substring(0, length - 3) + "...";
  }
}

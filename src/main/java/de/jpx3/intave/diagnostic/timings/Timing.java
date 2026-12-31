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

package de.jpx3.intave.diagnostic.timings;

import de.jpx3.intave.IntaveControl;

import java.util.List;

public final class Timing {
  private final String name;
  private final Type type;
  private final Timing aggregate;
  private final TimingData data = new TimingData();

  Timing(String name, Type type, Timing aggregate) {
    this.name = name;
    this.type = type;
    this.aggregate = aggregate;
  }

  public String name() {
    return name;
  }

  public Type type() {
    return type;
  }

  public void recordSince(long startNanos) {
    if (IntaveControl.USE_TIMINGS) {
      recordDuration(System.nanoTime() - startNanos);
    }
  }

  public void recordDuration(long nanos) {
    data.addDuration(nanos);
    if (aggregate != null) {
      aggregate.data.addDuration(nanos);
    }
  }

  public long recordedCalls() {
    return data.calls();
  }

  public long totalDurationNanos() {
    return data.totalDuration();
  }

  public List<TimingData.DurationBucket> callDurationHistogram(int maximumBucketCount) {
    return data.durationHistogram(maximumBucketCount);
  }

  public Snapshot snapshot() {
    return new Snapshot(name, recordedCalls(), totalDurationNanos(), data.p99Duration());
  }

  public enum Type {
    GENERAL,
    EVENT,
    PACKET
  }

  public static final class Snapshot {
    private final String name;
    private final long recordedCalls;
    private final long totalDurationNanos;
    private final long p99CallDurationNanos;

    private Snapshot(String name, long recordedCalls, long totalDurationNanos, long p99CallDurationNanos) {
      this.name = name;
      this.recordedCalls = recordedCalls;
      this.totalDurationNanos = totalDurationNanos;
      this.p99CallDurationNanos = p99CallDurationNanos;
    }

    public String name() {
      return name;
    }

    public long recordedCalls() {
      return recordedCalls;
    }

    public long totalDurationNanos() {
      return totalDurationNanos;
    }

    public double totalDurationMillis() {
      return totalDurationNanos / 1_000_000d;
    }

    public double averageCallDurationInNanos() {
      return totalDurationNanos / Math.max(1d, recordedCalls);
    }

    public double averageCallDurationInMillis() {
      return averageCallDurationInNanos() / 1_000_000d;
    }

    public long p99CallDurationInNanos() {
      return p99CallDurationNanos;
    }

    public double p99CallDurationInMillis() {
      return p99CallDurationNanos / 1_000_000d;
    }
  }
}

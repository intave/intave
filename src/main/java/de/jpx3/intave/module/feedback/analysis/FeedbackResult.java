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

package de.jpx3.intave.module.feedback.analysis;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.packet.contract.PacketType.Server;

/** A resolution only has a round-trip time if the client acknowledged the request. */
public final class FeedbackResult {
  private final FeedbackEvent context;
  private final FeedbackStatus status;
  private final long receivedNanos, clientTick;

  FeedbackResult(FeedbackEvent context, FeedbackStatus status, long receivedNanos, long clientTick) {
    this.context = context;
    this.status = status;
    this.receivedNanos = measured() ? receivedNanos : -1;
    this.clientTick = clientTick;
  }

  public FeedbackEvent context() {
    return context;
  }

  public FeedbackStatus status() {
    return status;
  }

  public @Nullable Server source() {
    return context.source();
  }

  public FeedbackPosition position() {
    return context.position();
  }

  public boolean measured() {
    return status == FeedbackStatus.ACKNOWLEDGED;
  }

  /** Monotonic arrival time, or -1 for an unmeasured resolution. */
  public long receivedNanos() {
    return receivedNanos;
  }

  public long clientTick() {
    return clientTick;
  }

  /** Elapsed nanoseconds, or -1 if unmeasured. */
  public long rttNanos() {
    return measured() ? receivedNanos - context.requestedNanos() : -1;
  }

  /** Elapsed milliseconds, or NaN if unmeasured. */
  public double rttMillis() {
    return measured() ? rttNanos() / 1_000_000.0 : Double.NaN;
  }
}

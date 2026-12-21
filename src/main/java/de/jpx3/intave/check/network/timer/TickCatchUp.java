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

package de.jpx3.intave.check.network.timer;

import java.util.ArrayDeque;
import java.util.Deque;

final class TickCatchUp {
  private static final long MAX_CATCH_UP_NANOS = 10 * PlayerTime.TICK_NANOS;
  private static final long WINDOW_NANOS = 1_000_000_000L;

  private long lastExcludedTick = Long.MIN_VALUE;
  private long lastHeartbeatSentAt;
  private long peakReplyDelay;
  private long recoveredDelay;

  private final Deque<Credit> credits = new ArrayDeque<>(2);
  private long availableNanos;

  void reset(long now) {
    lastExcludedTick = now;
    peakReplyDelay = 0;
    recoveredDelay = 0;
    credits.clear();
    availableNanos = 0;
  }

  void recordReply(long sentAt, long receivedAt) {
    lastHeartbeatSentAt = sentAt;
    peakReplyDelay = Math.max(peakReplyDelay, receivedAt - sentAt);
  }

  void recordMovement(long now) {
    // Several movements can precede the next reply. Measure the drop only once per batch.
    if (peakReplyDelay > 0) {
      long heartbeatAge = now - lastHeartbeatSentAt;
      recoveredDelay = Math.max(0L, peakReplyDelay - heartbeatAge);
      peakReplyDelay = 0;
    }
  }

  void recordAdvance(long previousTime, long limit, boolean reportsEveryTick, long now) {
    long advance = limit - Math.max(previousTime, lastExcludedTick);
    if (!reportsEveryTick) {
      // Clients that omit idle ticks need a measured drop in reply delay to explain the gap.
      advance = Math.min(advance, recoveredDelay);
      recoveredDelay = 0;
    }
    if (advance <= 0) {
      return;
    }

    expire(now);
    long granted = Math.min(advance, MAX_CATCH_UP_NANOS - availableNanos);
    if (granted > 0) {
      credits.addLast(new Credit(granted, now + WINDOW_NANOS));
      availableNanos += granted;
    }
  }

  long adjustTick(long tickTime, long now) {
    if (availableNanos == 0) {
      return tickTime;
    }
    expire(now);
    // Each advance expires independently. Use the oldest first.
    while (tickTime > now && !credits.isEmpty()) {
      Credit credit = credits.getFirst();
      long used = Math.min(tickTime - now, credit.remainingNanos);
      tickTime -= used;
      availableNanos -= used;
      credit.remainingNanos -= used;
      if (credit.remainingNanos == 0) {
        credits.removeFirst();
      }
    }
    return tickTime;
  }

  private void expire(long now) {
    while (!credits.isEmpty() && now - credits.getFirst().expiresAt >= 0) {
      availableNanos -= credits.removeFirst().remainingNanos;
    }
  }

  private static final class Credit {
    private long remainingNanos;
    private final long expiresAt;

    private Credit(long remainingNanos, long expiresAt) {
      this.remainingNanos = remainingNanos;
      this.expiresAt = expiresAt;
    }
  }
}

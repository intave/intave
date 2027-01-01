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
  private long lastTickAt = Long.MIN_VALUE;
  private boolean firstTickAfterJoin;
  private long heartbeatAgeAtTick;
  private long lastHeartbeatSentAt;
  private long peakReplyDelay;
  private long recoveredDelay;

  private final Deque<Credit> credits = new ArrayDeque<>(2);
  private long availableNanos;

  void resetForJoin(long now) {
    reset(now);
    firstTickAfterJoin = true;
  }

  void reset(long now) {
    lastExcludedTick = now;
    lastTickAt = Long.MIN_VALUE;
    firstTickAfterJoin = false;
    peakReplyDelay = 0;
    recoveredDelay = 0;
    clearCredits();
  }

  long teleportTick(long time, long now) {
    // Login can arrive in a frame that already owes ticks. Only count the first
    // teleport if a full tick elapsed on the new clock before the frame ended.
    boolean delayedJoin = firstTickAfterJoin && now - Math.max(time, lastExcludedTick) >= PlayerTime.TICK_NANOS;
    if (lastTickAt == Long.MIN_VALUE && !delayedJoin) {
      reset(now);
      return time;
    }

    // The teleport still closes a real client tick. Spend credit for that tick only,
    // then let the next heartbeat account for any delay in processing the teleport.
    long tickTime = adjustTick(time + PlayerTime.TICK_NANOS, now);
    clearCredits();
    return tickTime;
  }

  private void clearCredits() {
    heartbeatAgeAtTick = 0;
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
    // The limit was confirmed by the preceding tick. Measure catch-up from that tick's
    // arrival so a delayed batch can repay the advance before it overtakes wall time.
    heartbeatAgeAtTick = reportsEveryTick && lastTickAt > limit ? lastTickAt - limit : 0;
    long granted = Math.min(advance, MAX_CATCH_UP_NANOS - availableNanos);
    if (granted > 0) {
      credits.addLast(new Credit(granted, now + WINDOW_NANOS));
      availableNanos += granted;
    }
  }

  long adjustTick(long tickTime, long now) {
    lastTickAt = now;
    firstTickAfterJoin = false;
    if (availableNanos == 0) {
      return tickTime;
    }
    expire(now);
    long targetTime = now - heartbeatAgeAtTick;
    // Each advance expires independently. Use the oldest first.
    while (tickTime > targetTime && !credits.isEmpty()) {
      Credit credit = credits.getFirst();
      long used = Math.min(tickTime - targetTime, credit.remainingNanos);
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

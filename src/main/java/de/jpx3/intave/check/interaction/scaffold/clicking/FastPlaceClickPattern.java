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

package de.jpx3.intave.check.interaction.scaffold.clicking;

final class FastPlaceClickPattern {
  private static final int EARLY_WINDOW = 64;
  private static final int FULL_WINDOW = 80;
  private final long[] recent = new long[8];
  private long lastTick;
  private long start;
  private long shortest = Long.MAX_VALUE;
  private long longest;
  private int active;
  private int consecutive;
  private int longestRun;
  private int placementTicks;
  private int doubles;
  private int lastDouble;
  private int regularGaps;
  private boolean invalid;

  /** Returns the number of active ticks supporting a report, or zero. */
  int sample(long tick, int uses, boolean placed) {
    if (uses == 0) {
      return 0;
    }
    if (tick - lastTick > 10) {
      reset();
    }
    consecutive = tick == lastTick + 1 ? consecutive + 1 : 1;
    longestRun = Math.max(longestRun, consecutive);
    lastTick = tick;
    if (active == 0) {
      start = tick;
    }

    // Reject evenly batched input from low frame rates using eight-interval spans.
    int index = active % recent.length;
    if (active >= recent.length) {
      long span = tick - recent[index];
      shortest = Math.min(shortest, span);
      longest = Math.max(longest, span);
    }
    recent[index] = tick;
    active++;
    if (placed) {
      placementTicks++;
    }

    // The secondary click accumulator advances only on active ticks.
    if (uses > 2) {
      invalid = true;
    } else if (uses == 2) {
      doubles++;
      if (lastDouble > 0) {
        int gap = active - lastDouble;
        if (gap < 5 || gap > 13) {
          invalid = true;
        } else if (gap >= 6 && gap <= 10) {
          regularGaps++;
        }
      }
      lastDouble = active;
    }
    if (active != EARLY_WINDOW && active != FULL_WINDOW) {
      return 0;
    }

    // A stack can run out before two full windows. Report early only if every
    // double-click gap is in the common range, otherwise collect the full window.
    long duration = tick - start + 1;
    boolean regular = active == EARLY_WINDOW
      ? doubles >= 8 && regularGaps == doubles - 1
      : doubles >= 9 && regularGaps * 4 >= (doubles - 1) * 3;
    boolean matches = !invalid && regular && placementTicks >= 4 && longestRun >= 4
      && duration >= active * 9 / 8 && duration <= active * 2 && longest - shortest >= 4;
    int evidence = matches ? active : 0;
    if (matches || active == FULL_WINDOW) {
      reset();
    }
    return evidence;
  }

  void reset() {
    active = 0;
    consecutive = 0;
    longestRun = 0;
    shortest = Long.MAX_VALUE;
    longest = 0;
    placementTicks = 0;
    doubles = 0;
    lastDouble = 0;
    regularGaps = 0;
    invalid = false;
  }
}

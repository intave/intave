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

import de.jpx3.intave.share.HistoryWindow;

import java.util.AbstractList;
import java.util.Collections;
import java.util.List;
import java.util.RandomAccess;
import java.util.stream.DoubleStream;

/**
 * One source-relative slice in request order. The first following sample is the
 * AFTER request (or the standalone/external anchor). Previous can be shorter
 * while a new subscription is warming up.
 */
public final class FeedbackWindow {
  private final FeedbackResult anchor;
  private final Samples previous, following;

  FeedbackWindow(FeedbackResult anchor, HistoryWindow<FeedbackResult> history, int following) {
    List<FeedbackResult> results = history.snapshotNewestFirst();
    Collections.reverse(results);
    int split = results.size() - Math.max(1, following);
    this.anchor = anchor;
    this.previous = new Samples(results.subList(0, split));
    this.following = new Samples(results.subList(split, split + following));
  }

  public FeedbackResult anchor() {
    return anchor;
  }

  public Samples previous() {
    return previous;
  }

  public Samples following() {
    return following;
  }

  public static final class Samples extends AbstractList<FeedbackResult> implements RandomAccess {
    private final List<FeedbackResult> results;

    private Samples(List<FeedbackResult> results) {
      this.results = results;
    }

    @Override public FeedbackResult get(int index) {
      return results.get(index);
    }

    @Override public int size() {
      return results.size();
    }

    private DoubleStream measuredRtts() {
      return results.stream().filter(FeedbackResult::measured).mapToDouble(FeedbackResult::rttMillis);
    }

    /** Milliseconds, or NaN if there are no measured replies. */
    public double medianRtt() {
      double[] values = measuredRtts().sorted().toArray();
      int n = values.length;
      return n == 0 ? Double.NaN : (values[(n - 1) / 2] + values[n / 2]) / 2;
    }

    public double maxRtt() {
      return measuredRtts().max().orElse(Double.NaN);
    }
  }
}

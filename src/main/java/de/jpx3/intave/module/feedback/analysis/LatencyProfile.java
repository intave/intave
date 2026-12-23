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
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.user.storage.FeedbackAnalysisStorage;
import de.jpx3.intave.user.storage.LatencyStorage;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static de.jpx3.intave.module.feedback.FeedbackOptions.*;

/** Connection-local statistics used by Hitbox. Only real replies contribute. */
public final class LatencyProfile {
  private final BooleanSupplier recentlyAttacked;
  private final Average general = new Average(500);
  private final Average far = new Average(500);
  private final Average near = new Average(250);
  private final Average combat = new Average(250);
  // Keep the order used by FeedbackAnalysisStorage.
  private final Average[] averages = {general, far, near, combat};
  private final Average recent = new Average(500);
  private final Distribution distribution = new Distribution();
  private final Map<DeviationCategory, Frequency> deviations = new EnumMap<>(DeviationCategory.class);
  private long lastDeviationRecheck = System.currentTimeMillis();
  private long lastFrequencyMismatchReport = System.currentTimeMillis();
  private String lastDeviationMessage = "";
  private final Deque<LatencyInfo> outliers = new ArrayDeque<>();

  LatencyProfile(BooleanSupplier recentlyAttacked) {
    this.recentlyAttacked = recentlyAttacked;
    for (DeviationCategory category : DeviationCategory.values()) deviations.put(category, new Frequency());
  }

  synchronized void load(FeedbackAnalysisStorage categories, LatencyStorage histogram) {
    long[] sums = categories.accumulatedLatencies();
    long[] counts = categories.counts();
    if (sums != null && counts != null) {
      int length = Math.min(averages.length, Math.min(sums.length, counts.length));
      for (int i = 0; i < length; i++) {
        averages[i].sum = sums[i];
        averages[i].count = counts[i];
      }
    }
    distribution.importFrom(histogram.latencyBuckets);
  }

  synchronized void save(FeedbackAnalysisStorage categories, LatencyStorage histogram) {
    long[] sums = new long[averages.length];
    long[] counts = new long[averages.length];
    for (int i = 0; i < averages.length; i++) {
      sums[i] = averages[i].sum;
      counts[i] = averages[i].count;
    }
    categories.setAccumulatedLatencies(sums);
    categories.setCounts(counts);
    histogram.latencyBuckets = distribution.latencyOccurrences.clone();
    histogram.buckets = histogram.latencyBuckets.length;
    histogram.lastUpdate = System.currentTimeMillis();
  }

  private Average averageFor(FeedbackEvent context) {
    if (context.entityFar()) return far;
    if (context.entityNear()) return near;
    return matches(TRACER_ENTITY_IS_NEAR_IN_COMBAT, context.options()) ? combat : general;
  }

  synchronized void record(FeedbackResult result) {
    FeedbackEvent context = result.context();
    Average average = averageFor(context);
    long delay = TimeUnit.NANOSECONDS.toMillis(result.rttNanos());
    long now = System.currentTimeMillis();
    boolean deviating = Math.abs(delay - recent.average()) > 100;
    distribution.addLatency(delay);
    recent.add(delay, now);
    Frequency frequency = deviations.get(DeviationCategory.of(context));
    if (deviating) frequency.deviating++;
    else frequency.natural++;

    if (now - lastDeviationRecheck > 4000) {
      lastDeviationRecheck = now;
      recheckDeviations(now);
    }

    if (average == near && recentlyAttacked.getAsBoolean() && delay > 100
      && latencyProbability(delay) < 0.0000033976731) {
      while (!outliers.isEmpty() && now - outliers.peekFirst().time > 3000) outliers.removeFirst();
      outliers.addLast(new LatencyInfo(delay, now, context.movedFarther()));
    }
    if (average == near || now - near.lastEntry > 1500) {
      average.add(delay, now);
    }
  }

  private void recheckDeviations(long now) {
    long natural = 0, deviating = 0;
    for (Frequency frequency : deviations.values()) {
      natural += frequency.natural;
      deviating += frequency.deviating;
    }
    Frequency movingAway = deviations.get(DeviationCategory.ENTITY_NEAR_FARING);
    if (movingAway.natural > 20 && movingAway.deviating > 10) {
      double naturalFrequency = movingAway.natural / (double) natural;
      double deviatingFrequency = movingAway.deviating / (double) deviating;
      if (deviatingFrequency / naturalFrequency > 3) {
        lastFrequencyMismatchReport = now;
        lastDeviationMessage = "nat: " + MathHelper.formatDouble(naturalFrequency * 100, 2)
          + " dev: " + MathHelper.formatDouble(deviatingFrequency * 100, 2) + "@" + movingAway.natural + "/" + movingAway.deviating;
      }
    }
    if (natural + deviating > 10000) {
      for (Frequency frequency : deviations.values()) {
        frequency.natural = (long) (frequency.natural / 1.3333);
        frequency.deviating = (long) (frequency.deviating / 1.3333);
      }
    }
  }

  public boolean recentlyDetectedForFreqMisrep() {
    return System.currentTimeMillis() - lastFrequencyMismatchReport < 8000;
  }

  public String lastFreqMisrepMessage() {
    return lastDeviationMessage;
  }

  public long entityLatencyDiscrepancy() {
    long baseline = generalLatency();
    long farLatency = far.average();
    if (farLatency > 0) baseline = (baseline + farLatency) / 2;
    if (baseline > 200) return -3;
    if (near.count < 100) return -1;
    if (general.count < 100) return -2;
    return entityNearLatency() - baseline;
  }

  public long entityNearLatency() {
    return near.average();
  }

  public long generalLatency() {
    return general.average();
  }

  public @Nullable LatencyInfo consumeHighestOutlier() {
    long now = System.currentTimeMillis();
    LatencyInfo highest = null;
    while (!outliers.isEmpty()) {
      LatencyInfo candidate = outliers.removeFirst();
      if (now - candidate.time <= 3000 && (highest == null || candidate.latency > highest.latency)) {
        highest = candidate;
      }
    }
    return highest;
  }

  public double meanLatency() {
    return distribution.mean();
  }

  public double stdDev() {
    return distribution.biasedStdDev(distribution.mean());
  }

  public double latencyProbability(long latency) {
    return distribution.biasedProbabilityOf(latency);
  }

  public static final class LatencyInfo {
    private final long latency, time;
    private final boolean faring;

    private LatencyInfo(long latency, long time, boolean faring) {
      this.latency = latency;
      this.time = time;
      this.faring = faring;
    }

    public boolean faring() {
      return faring;
    }

    public long latency() {
      return latency;
    }
  }

  private enum DeviationCategory {
    GENERAL, ENTITY_NEAR_NEARING, ENTITY_NEAR_FARING, ENTITY_FAR_NEARING, ENTITY_FAR_FARING;

    static DeviationCategory of(FeedbackEvent context) {
      if (context.entityNear() && context.movedCloser()) return ENTITY_NEAR_NEARING;
      if (context.entityNear() && context.movedFarther()) return ENTITY_NEAR_FARING;
      if (context.entityFar() && context.movedCloser()) return ENTITY_FAR_NEARING;
      if (context.entityFar() && context.movedFarther()) return ENTITY_FAR_FARING;
      return GENERAL;
    }
  }

  private static final class Frequency {
    private long natural, deviating;
  }

  private static final class Average {
    private final int limit;
    private long sum, count, lastEntry;

    Average(int limit) {
      this.limit = limit;
    }

    void add(long delay, long now) {
      sum += Math.min(delay, 1000);
      if (++count > limit) {
        sum /= 2;
        count /= 2;
      }
      lastEntry = now;
    }

    long average() {
      return count == 0 ? 0 : sum / count;
    }
  }

  private static final class Distribution {
    private static final int MAX_LATENCY = 1000;
    private static final int LATENCY_BUCKETS = 100;
    private static final int BUCKET_WIDTH = MAX_LATENCY / LATENCY_BUCKETS;
    private static final double BIAS_DISTANCE = 300;
    private final long[] latencyOccurrences = new long[LATENCY_BUCKETS];
    private long size = 0;

    void addLatency(long latency) {
      if (latency > MAX_LATENCY || latency < 0) {
        return;
      }
      int bucket = (int) Math.min(latency, MAX_LATENCY - 1) / BUCKET_WIDTH;
      latencyOccurrences[bucket]++;
      size++;
      if (size > 9999) {
        // divide all by 2
        for (int i = 0; i < LATENCY_BUCKETS; i++) {
          latencyOccurrences[i] >>= 1;
        }
        size >>= 1;
      }
    }

    double mean() {
      long sum = 0;
      for (int i = 0; i < LATENCY_BUCKETS; i++) {
        sum += latencyOccurrences[i] * i * BUCKET_WIDTH;
      }
      return (double) sum / size;
    }

    double biasedStdDev(double mean) {
      double sum = 0;
      for (int i = 0; i < LATENCY_BUCKETS; i++) {
        double dist = Math.abs(i * BUCKET_WIDTH - mean);
        double weight = Math.exp(-dist / BIAS_DISTANCE);
        sum += Math.pow(dist, 2) * latencyOccurrences[i] * weight;
      }
      return Math.max(Math.sqrt(sum / size), 25);
    }

    double biasedProbabilityOf(long latency) {
      double mean = mean();
      if (latency < mean) {
        return 100;
      }
      double stdDev = biasedStdDev(mean);
      if (latency < mean + stdDev) {
        return 100;
      }
      return Math.exp(-Math.pow(latency - mean, 2) / (2 * Math.pow(stdDev, 2))) / (stdDev * Math.sqrt(2 * Math.PI));
    }

    void importFrom(long[] latencyOccurrences) {
      if (latencyOccurrences == null || latencyOccurrences.length != LATENCY_BUCKETS) {
        // nothing to import
        return;
      }
      System.arraycopy(latencyOccurrences, 0, this.latencyOccurrences, 0, LATENCY_BUCKETS);
      size = Arrays.stream(latencyOccurrences).sum();
    }
  }
}

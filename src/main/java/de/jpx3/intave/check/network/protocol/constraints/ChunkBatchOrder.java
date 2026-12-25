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

package de.jpx3.intave.check.network.protocol.constraints;

import java.util.ArrayDeque;
import java.util.Deque;

import static de.jpx3.intave.check.network.protocol.constraints.ClientTickOrder.Action.CHUNK_BATCH;

public final class ChunkBatchOrder {
  // The client samples only positive batches, but acknowledges every finish.
  private final Deque<Boolean> samples = new ArrayDeque<>();
  private boolean synchronizedStream;
  private float lastRate;
  private int weight;

  public void reset(boolean joined) {
    samples.clear();
    synchronizedStream = joined;
    lastRate = joined ? 3.5F : Float.NaN;
    weight = 1;
  }

  public void synchronize() {
    // When attaching mid-session, the first matched main-thread reply lets
    // earlier asynchronous acknowledgements drain before counting batches.
    synchronizedStream = true;
  }

  public void sent(int size) {
    samples.addLast(size > 0);
  }

  public void received(float rate, ClientTickOrder order) {
    Boolean sample = samples.pollFirst();
    if (!synchronizedStream) {
      return;
    }
    if (sample == null) {
      order.rejectResponse(CHUNK_BATCH, "chunk acknowledgement without a batch");
      return;
    }

    boolean valid = Float.isFinite(rate) && rate > 0 && (Float.isNaN(lastRate) || reachable(rate, sample));
    if (!valid) {
      order.rejectResponse(CHUNK_BATCH, "impossible chunk rate " + rate + " after " + lastRate
        + " weight=" + weight + " sampled=" + sample);
    }
    if (sample) {
      weight = Math.min(49, weight + 1);
    }
    // Avoid cascading violations if a single measurement was corrupted.
    lastRate = valid ? rate : Float.NaN;
  }

  private boolean reachable(float rate, boolean sample) {
    if (!sample) {
      return rate == lastRate;
    }
    // ChunkBatchSizeCalculator clamps the duration to [mean/3, mean*3]
    // before averaging. Rate is reciprocal duration. Both reports round to float.
    double minimum = Math.nextDown(lastRate) * (weight + 1.0) / (weight + 3.0);
    double maximum = Math.nextUp(lastRate) * (weight + 1.0) / (weight + 1.0 / 3.0);
    return rate >= Math.nextDown((float) minimum) && rate <= Math.nextUp((float) maximum);
  }
}

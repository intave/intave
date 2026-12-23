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

package de.jpx3.intave.module.debug;

import de.jpx3.intave.module.feedback.analysis.FeedbackSubscription;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.wire.entity.EntityMetadataWirePacket;
import de.jpx3.intave.packet.wire.entity.EntityPositionWirePacket;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.share.ChatComponent;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;

import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_19_4;

final class PingOverlay implements DebugOverlay.Ticking {
  private static final int COLUMNS = 32, ROWS = 4;
  private static final int[] BUCKET_STARTS = {0, 10, 25, 50, 100, 200, 500};
  private static final String BAR = "██████████";
  private static final String HISTORY = "#59D8AA", DISTRIBUTION = "#FFBC55", TRACK = "#354555";

  private final long[] samples = new long[HISTOGRAM_SAMPLE_LIMIT];
  private int next, count;
  private boolean dirty;
  private int refreshInTicks;
  private Position anchor;
  private int entityId;

  private FeedbackSubscription subscription;

  @Override
  public void subscribe(User user) {
    if (subscription == null && user.protocolVersion() >= VER_1_19_4) {
      subscription = user.meta().connection().feedback().onReply(
        result -> record(TimeUnit.NANOSECONDS.toMillis(result.rttNanos()))
      );
    }
  }

  @Override
  public void close() {
    if (subscription != null) subscription.close();
    subscription = null;
  }

  private void record(long millis) {
    samples[next] = millis;
    next = (next + 1) % samples.length;
    count = Math.min(count + 1, samples.length);
    dirty = true;
  }

  @Override
  public IntStream entityIds() {
    return anchor == null ? IntStream.empty() : IntStream.of(entityId);
  }

  @Override
  public void update(User user, IntUnaryOperator allocate, Consumer<int[]> destroy) {
    int protocol = user.protocolVersion();
    if (protocol < VER_1_19_4) return;
    MovementMetadata movement = user.meta().movement();
    Position eyes = movement.position().add(0, movement.eyeHeight(), 0);
    if (anchor == null) {
      anchor = eyes;
      entityId = allocate.applyAsInt(1);
      PacketSender.sendSilently(user, EntitySpawnWirePacket.textDisplay(protocol, entityId, UUID.randomUUID(), eyes));
      PacketSender.sendSilently(user, EntityMetadataWirePacket.billboardPanel(protocol, entityId, content(protocol),
        -0.975f, -0.4f, -PANEL_DEPTH, 0.2625f, true));
    } else {
      if (!eyes.equals(anchor)) {
        anchor = eyes;
        PacketSender.sendSilently(user, EntityPositionWirePacket.teleport(protocol, entityId, eyes));
      }
      if (refreshInTicks > 0) refreshInTicks--;
      if (!dirty || refreshInTicks > 0) return;
      PacketSender.sendSilently(user, EntityMetadataWirePacket.textDisplayContent(protocol, entityId, content(protocol)));
    }
    dirty = false;
    refreshInTicks = count == 0 ? 0 : 4;
  }

  private ChatComponent content(int protocol) {
    InspectionText text = new InspectionText(protocol);
    text.line(null, "Feedback latency", "white");
    if (count == 0) {
      text.line(null, "Waiting for a feedback reply", "gray");
      return text.component();
    }
    long[] sorted = Arrays.copyOf(samples, count);
    Arrays.sort(sorted);
    long latest = samples[(next + samples.length - 1) % samples.length];
    long p95 = sorted[(95 * count - 1) / 100];
    text.reading("Latest", latest + " ms");
    text.append("    P95 ", "gray");
    text.append(p95 + " ms", "white");
    history(text);
    text.line(null, "Distribution    " + count + (count == 1 ? " reply" : " replies"), "white");
    distribution(text, sorted);
    return text.component();
  }

  private void history(InspectionText text) {
    int visible = Math.min(count, COLUMNS);
    int first = (next + samples.length - visible) % samples.length;
    long peak = 0;
    for (int i = 0; i < visible; i++) {
      peak = Math.max(peak, samples[(first + i) % samples.length]);
    }
    long scale = Math.max(50, ((peak + 49) / 50) * 50);
    text.line(null, "0–" + scale + " ms    Newest →", "gray");

    int[] heights = new int[COLUMNS];
    for (int i = 0; i < visible; i++) {
      long millis = samples[(first + i) % samples.length];
      heights[COLUMNS - visible + i] = Math.max(1, (int) Math.round((double) millis * (2 * ROWS) / scale));
    }
    for (int row = ROWS - 1; row >= 0; row--) {
      text.append("\n", TRACK);
      StringBuilder run = new StringBuilder(COLUMNS);
      boolean filled = false;
      for (int height : heights) {
        int level = height - 2 * row;
        if (filled != (level > 0)) {
          if (run.length() > 0) text.append(run.toString(), filled ? HISTORY : TRACK);
          run.setLength(0);
          filled = level > 0;
        }
        run.append(level == 1 ? '▄' : '█');
      }
      text.append(run.toString(), filled ? HISTORY : TRACK);
    }
  }

  private void distribution(InspectionText text, long[] sorted) {
    int end = 0;
    for (int i = 0; i < BUCKET_STARTS.length; i++) {
      int start = end;
      boolean last = i + 1 == BUCKET_STARTS.length;
      while (end < count && (last || sorted[end] < BUCKET_STARTS[i + 1])) end++;
      int replies = end - start;
      int width = replies == 0 ? 0 : Math.max(1, Math.round((float) replies * BAR.length() / count));
      String range = last ? BUCKET_STARTS[i] + "+" : BUCKET_STARTS[i] + "–" + (BUCKET_STARTS[i + 1] - 1);
      text.line(null, BAR.substring(0, width), DISTRIBUTION);
      text.append(BAR.substring(width), TRACK);
      text.append("   " + range + " ms   ", "gray");
      text.append(Integer.toString(replies), "white");
    }
  }
}

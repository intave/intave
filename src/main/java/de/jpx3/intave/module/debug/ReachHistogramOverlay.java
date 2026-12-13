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

import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.wire.entity.EntityMetadataWirePacket;
import de.jpx3.intave.packet.wire.entity.EntityPositionWirePacket;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.share.ChatComponent;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;

import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

import static de.jpx3.intave.math.MathHelper.formatDouble;

final class ReachHistogramOverlay implements DebugOverlay.Ticking {
  private static final int MAX_BLOCKS = 4;
  private static final int BINS_PER_BLOCK = 4;
  private static final int BIN_COUNT = MAX_BLOCKS * BINS_PER_BLOCK;
  private static final String BAR = "██████████";
  // The extra counter tracks measurements above the plotted range in the same rolling window.
  private final int[] distribution = new int[BIN_COUNT + 1];
  private final int[] history = new int[HISTOGRAM_SAMPLE_LIMIT];
  private int next, count;
  private double latest;
  private boolean dirty;
  private Position anchor;
  private int entityId;

  void record(double blocks) {
    int bucket = blocks > MAX_BLOCKS ? BIN_COUNT : Math.min((int) (blocks * BINS_PER_BLOCK), BIN_COUNT - 1);
    if (count == history.length) distribution[history[next]]--;
    else count++;
    history[next] = bucket;
    next = (next + 1) % history.length;
    distribution[bucket]++;
    latest = blocks;
    dirty = true;
  }

  @Override
  public IntStream entityIds() {
    return anchor == null ? IntStream.empty() : IntStream.of(entityId);
  }

  @Override
  public void update(User user, IntUnaryOperator allocate, Consumer<int[]> destroy) {
    int protocol = user.protocolVersion();
    MovementMetadata movement = user.meta().movement();
    Position eyes = movement.position().add(0, movement.eyeHeight(), 0);
    if (anchor == null) {
      entityId = allocate.applyAsInt(1);
      PacketSender.sendSilently(user, EntitySpawnWirePacket.textDisplay(protocol, entityId, UUID.randomUUID(), eyes));
      PacketSender.sendSilently(user, EntityMetadataWirePacket.billboardPanel(protocol, entityId, content(protocol),
        0.9375f, -0.75f, -PANEL_DEPTH, 0.28125f, true));
    } else {
      if (!eyes.equals(anchor)) {
        PacketSender.sendSilently(user, EntityPositionWirePacket.teleport(protocol, entityId, eyes));
      }
      if (dirty) PacketSender.sendSilently(user, EntityMetadataWirePacket.textDisplayContent(protocol, entityId, content(protocol)));
    }
    anchor = eyes;
    dirty = false;
  }

  private ChatComponent content(int protocol) {
    InspectionText text = new InspectionText(protocol);
    text.line(null, "Reach histogram", "white");
    if (count == 0) {
      text.line(null, "Waiting for a measured attack", "gray");
      return text.component();
    }
    text.reading("Latest", formatDouble(latest, 3) + " blocks");
    text.line(null, count + (count == 1 ? " measured attack" : " measured attacks"), "gray");
    if (distribution[BIN_COUNT] > 0) text.append("    Above " + MAX_BLOCKS + " blocks   " + distribution[BIN_COUNT], "gold");
    for (int i = 0; i < BIN_COUNT; i++) {
      int hits = distribution[i];
      int width = hits == 0 ? 0 : Math.max(1, Math.round((float) hits * BAR.length() / count));
      text.line(null, BAR.substring(0, width), "#59D8AA");
      text.append(BAR.substring(width), "#354555");
      String range = formatDouble((double) i / BINS_PER_BLOCK, 2)
        + (i == BIN_COUNT - 1 ? "–" : "–<") + formatDouble((double) (i + 1) / BINS_PER_BLOCK, 2);
      text.append("   " + range + "   ", "gray");
      text.append(Integer.toString(hits), "white");
    }
    return text.component();
  }
}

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
import de.jpx3.intave.packet.injection.PacketCounter;
import de.jpx3.intave.packet.wire.entity.EntityMetadataWirePacket;
import de.jpx3.intave.packet.wire.entity.EntityPositionWirePacket;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.share.ChatComponent;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

import static de.jpx3.intave.packet.PacketDirection.SERVERBOUND;
import static de.jpx3.intave.user.MessageChannel.DEBUG_PING;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_19_4;

final class PacketTrafficOverlay implements DebugOverlay.Ticking {
  private static final int VISIBLE_TYPES = 20, VISIBLE_BELOW_PING = 10;
  private static final int DOWN_SCROLL_PITCH = 70; // Positive Minecraft pitch looks down.
  private static final String[] BYTE_UNITS = {"B", "KiB", "MiB", "GiB", "TiB", "PiB", "EiB"};
  private final NumberFormat numbers = NumberFormat.getIntegerInstance(Locale.ROOT);
  private PacketTrafficSort sort = PacketTrafficSort.BYTES;
  private int firstRow, maxFirstRow, scrollStep, scrollCooldown;
  private int refreshInTicks;
  private int entityId;
  private int rowLimit;
  private Position anchor;

  void setSort(PacketTrafficSort sort) {
    this.sort = sort;
    firstRow = 0;
    scrollCooldown = 4;
    refreshInTicks = 0;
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
    boolean first = anchor == null;
    if (first) {
      entityId = allocate.applyAsInt(1);
    } else if (!eyes.equals(anchor)) {
      PacketSender.sendSilently(user, EntityPositionWirePacket.teleport(protocol, entityId, eyes));
    }
    anchor = eyes;
    int availableRows = user.receives(DEBUG_PING) ? VISIBLE_BELOW_PING : VISIBLE_TYPES;
    if (availableRows != rowLimit) {
      rowLimit = availableRows;
      refreshInTicks = 0;
    }
    if (scroll(movement.rotationPitch())) refreshInTicks = 0;
    if (--refreshInTicks > 0) return;

    ChatComponent text = content(user);
    if (first) {
      PacketSender.sendSilently(user, EntitySpawnWirePacket.textDisplay(protocol, entityId, UUID.randomUUID(), eyes));
      PacketSender.sendSilently(user, EntityMetadataWirePacket.billboardPanel(protocol, entityId, text,
        -1.0375f, -1.3125f, -PANEL_DEPTH, 0.3f, true));
    } else {
      PacketSender.sendSilently(user, EntityMetadataWirePacket.textDisplayContent(protocol, entityId, text));
    }
    refreshInTicks = 20;
  }

  private boolean scroll(float pitch) {
    int step = 0;
    if (pitch < 0 || pitch >= DOWN_SCROLL_PITCH) {
      float travel = pitch < 0 ? -pitch : pitch - DOWN_SCROLL_PITCH;
      step = 1;
      if (travel >= 50) step = 3;
      else if (travel >= 20) step = 2;
      if (pitch < 0) step = -step;
    }
    boolean changed = step != scrollStep;
    if (Integer.signum(step) != Integer.signum(scrollStep)) scrollCooldown = 0;
    scrollStep = step;
    if (maxFirstRow == 0 || step == 0) {
      scrollCooldown = 0;
      return maxFirstRow > 0 && changed;
    }
    if (scrollCooldown > 0) {
      scrollCooldown--;
      return changed;
    }
    scrollCooldown = 3;
    int next = Math.max(0, Math.min(maxFirstRow, firstRow + step));
    if (next == firstRow) return changed;
    firstRow = next;
    return true;
  }

  private ChatComponent content(User user) {
    List<PacketCounter> rows = new ArrayList<>(user.binding().packetCounters());
    rows.sort(sort.order);
    maxFirstRow = Math.max(0, rows.size() - rowLimit);
    firstRow = Math.min(firstRow, maxFirstRow);
    int end = Math.min(firstRow + rowLimit, rows.size());
    int thumbSize = maxFirstRow == 0 ? 0 : Math.max(1, Math.min(rowLimit - 1, Math.round((float) rowLimit * rowLimit / rows.size())));
    int thumbTop = maxFirstRow == 0 ? 0 : Math.round((float) firstRow * (rowLimit - thumbSize) / maxFirstRow);
    InspectionText text = new InspectionText(user.protocolVersion());
    text.line(null, "Packet traffic", "white");
    text.append("    " + sort.label, "gray");
    if (maxFirstRow > 0) {
      text.append("    " + (firstRow + 1) + "–" + end + " of " + rows.size(), "gray");
      scrollHint(text);
    }
    for (int index = firstRow; index < end; index++) {
      if (thumbSize > 0) {
        int row = index - firstRow;
        boolean thumb = row >= thumbTop && row < thumbTop + thumbSize;
        text.append("\n▌ ", thumb ? "#8DE8FF" : "#465B6C");
      } else {
        text.append("\n", "white");
      }
      appendRow(text, rows.get(index));
    }
    return text.component();
  }

  private void scrollHint(InspectionText text) {
    text.line(null, "↑", scrollStep < 0 ? "#8DE8FF" : "gray");
    text.append("    ↓", scrollStep > 0 ? "#8DE8FF" : "gray");
    if (scrollStep == 0) return;
    String status;
    if (scrollStep < 0 && firstRow == 0) status = "At top";
    else if (scrollStep > 0 && firstRow == maxFirstRow) status = "At bottom";
    else status = scrollStep < 0 ? "Scrolling up" : "Scrolling down";
    text.append("    " + status, "white");
  }

  private void appendRow(InspectionText text, PacketCounter counter) {
    boolean inbound = counter.type().direction() == SERVERBOUND;
    String direction = inbound ? "IN  " : "OUT  ";
    String color = inbound ? "#59D8AA" : "#FFBC55";
    text.append(direction, color);
    text.append(counter.type().registryName().toLowerCase(Locale.ROOT), "white");
    String unit = counter.count() == 1 ? " pkt   " : " pkts   ";
    text.append("   " + numbers.format(counter.count()) + unit + formatBytes(counter.bytes()), "gray");
  }

  static String formatBytes(long bytes) {
    if (bytes < 1024) return bytes + " B";
    double size = bytes;
    int unit = 0;
    // Promote when rounding to one decimal would show 1024.0 in the smaller unit.
    while (size >= 1023.95 && unit < BYTE_UNITS.length - 1) {
      size /= 1024;
      unit++;
    }
    return String.format(Locale.ROOT, "%.1f %s", size, BYTE_UNITS[unit]);
  }
}

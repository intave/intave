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

package de.jpx3.intave.module.feedback;

import com.google.common.collect.MapMaker;
import de.jpx3.intave.packet.contract.PacketContract;
import de.jpx3.intave.packet.contract.TypedPacketContract;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;

import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;

/** Per-connection FIFO owned by the client's packet event loop. */
public final class OutboundPacketBuffer {
  private final Deque<Entry> pending = new ArrayDeque<>();
  // Weak identity keys also expire if another listener aborts the enclosing send plan.
  private final Map<PacketContract, Boolean> replays = new MapMaker().weakKeys().concurrencyLevel(1).makeMap();
  private boolean blinking;

  public boolean isBlinking() {
    return blinking;
  }

  int size() {
    return pending.size();
  }

  boolean isReplay(PacketContract packet) {
    return replays.remove(packet) != null;
  }

  void holdForBlink(PacketSendEvent event, int protocol) {
    pending.addLast(new Entry(snapshot(event, protocol), 0));
    blinking = true;
  }

  void delayUntil(PacketSendEvent event, int protocol, long due) {
    Entry last = pending.peekLast();
    // A packet with a shorter delay must still follow the packets already held.
    pending.addLast(new Entry(snapshot(event, protocol), last == null ? due : Math.max(due, last.due)));
  }

  void releaseBefore(PacketSendEvent event, long now) {
    // Keep timed backlogs within the native send plan's expansion limit as well.
    int limit = Math.min(pending.size(), blinking && pending.size() > 100 ? 10 : 100);
    for (int i = 0; i < limit; i++) {
      Entry first = pending.getFirst();
      if (!blinking && first.due - now > 0) {
        break;
      }
      pending.removeFirst();
      replays.put(first.packet.contract(), Boolean.TRUE);
      event.addSendBefore(first.packet);
    }
    blinking = blinking && !pending.isEmpty();
  }

  void clear() {
    pending.clear();
    replays.clear();
    blinking = false;
  }

  private static TypedPacketContract snapshot(PacketSendEvent event, int protocol) {
    ByteBuf frame = Unpooled.buffer();
    try {
      WirePackets.encodePacket(PLAY, event.typedPacket(), protocol, frame);
      PacketContract copy = WirePackets.decodePacket(CLIENTBOUND, PLAY, protocol, frame);
      return copy.typedTo(event.packetType());
    } finally {
      frame.release();
    }
  }

  private static final class Entry {
    private final TypedPacketContract packet;
    private final long due;

    private Entry(TypedPacketContract packet, long due) {
      this.packet = packet;
      this.due = due;
    }
  }
}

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

package de.jpx3.intave.packet.wire.world;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.immutable.TickingStepPacket;
import io.netty.buffer.ByteBuf;

public final class TickingStepWirePacket implements TickingStepPacket {
  public static final StreamCodec<ByteBuf, ByteBuf, TickingStepWirePacket> STREAM_CODEC =
    ByteBufStreamCodecs.VARINT.beforeAndAfter(TickingStepWirePacket::new, TickingStepWirePacket::ticks);

  private final int ticks;

  public TickingStepWirePacket() {
    this(0);
  }

  private TickingStepWirePacket(int ticks) {
    this.ticks = ticks;
  }

  @Override public int ticks() { return ticks; }
  @Override public boolean appliesTo(int protocol) { return protocol >= 765; }
}

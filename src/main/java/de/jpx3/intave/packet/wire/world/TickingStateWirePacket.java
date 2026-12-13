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
import de.jpx3.intave.packet.contract.immutable.TickingStatePacket;
import io.netty.buffer.ByteBuf;

public final class TickingStateWirePacket implements TickingStatePacket {
  public static final StreamCodec<ByteBuf, ByteBuf, TickingStateWirePacket> STREAM_CODEC =
    StreamCodec.compound(ByteBufStreamCodecs.FLOAT, TickingStateWirePacket::tickRate,
      ByteBufStreamCodecs.BOOLEAN, TickingStateWirePacket::frozen, TickingStateWirePacket::new);

  private final float tickRate;
  private final boolean frozen;

  public TickingStateWirePacket() {
    this(20f, false);
  }

  private TickingStateWirePacket(float tickRate, boolean frozen) {
    this.tickRate = tickRate;
    this.frozen = frozen;
  }

  @Override public float tickRate() { return tickRate; }
  @Override public boolean frozen() { return frozen; }
  @Override public boolean appliesTo(int protocol) { return protocol >= 765; }
}

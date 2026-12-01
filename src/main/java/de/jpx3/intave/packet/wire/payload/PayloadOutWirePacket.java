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

package de.jpx3.intave.packet.wire.payload;

import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.mutable.MutablePayloadOutPacket;
import io.netty.buffer.ByteBuf;

public final class PayloadOutWirePacket extends AbstractPayloadWirePacket implements MutablePayloadOutPacket {
	public static final StreamCodec<ByteBuf, ByteBuf, PayloadOutWirePacket> STREAM_CODEC =
		StreamCodec.ofMember(PayloadOutWirePacket::encode, PayloadOutWirePacket::new);

	public PayloadOutWirePacket() {
		super("", new byte[0]);
	}

	private PayloadOutWirePacket(ByteBuf input) {
		super(input);
	}

	@Override
	public boolean appliesTo(int protocolVersion) {
		return protocolVersion >= 47;
	}
}

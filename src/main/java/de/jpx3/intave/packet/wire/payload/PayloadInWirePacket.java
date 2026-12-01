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

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.mutable.MutablePayloadInPacket;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.util.Optional;

public class PayloadInWirePacket extends AbstractPayloadWirePacket implements MutablePayloadInPacket {
	public static final StreamCodec<ByteBuf, ByteBuf, PayloadInWirePacket> STREAM_CODEC =
		StreamCodec.ofMember(PayloadInWirePacket::encode, PayloadInWirePacket::new);

	public PayloadInWirePacket() {
		this("", new byte[0]);
	}

	public PayloadInWirePacket(String tag, byte[] payload) {
		super(tag, payload);
	}

	private PayloadInWirePacket(ByteBuf input) {
		super(input);
	}

	@Override
	public byte[] payload() {
		markMutated();
		return this.payload;
	}

	@Override
	public Optional<String> clientBrand() {
		if (!"MC|Brand".equalsIgnoreCase(tag) && !"minecraft:brand".equalsIgnoreCase(tag)) {
			return Optional.empty();
		}
		ByteBuf input = Unpooled.wrappedBuffer(payload);
		try {
			return Optional.of(ByteBufStreamCodecs.VARINT_STRING.decode(input));
		} catch (RuntimeException malformedPayload) {
			return Optional.empty();
		} finally {
			input.release();
		}
	}

	@Override
	public boolean appliesTo(int protocolVersion) {
		return protocolVersion >= 47;
	}
}

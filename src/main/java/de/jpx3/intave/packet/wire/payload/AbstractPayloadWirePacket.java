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

import de.jpx3.intave.packet.contract.mutable.MutableCustomPayload;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.bytes;

abstract class AbstractPayloadWirePacket extends AbstractMutable implements MutableCustomPayload {
	protected String tag;
	protected byte[] payload;

	AbstractPayloadWirePacket(String tag, byte[] payload) {
		this.tag = tag;
		this.payload = payload;
	}

	AbstractPayloadWirePacket(ByteBuf input, boolean legacy) {
		this.tag = VARINT_STRING.decode(input);
		this.payload = bytes(input, legacy ? input.readShort() : input.readableBytes());
	}

	final void encode(ByteBuf output, boolean legacy) {
		VARINT_STRING.encode(output, tag);
		if (legacy) {
			if (payload.length > Short.MAX_VALUE) throw new IllegalArgumentException("Legacy payload too large");
			output.writeShort(payload.length);
		}
		output.writeBytes(payload);
	}

	@Override
	public String tag() {
		return tag;
	}

	@Override
	public byte[] copyPayload() {
		return payload.clone();
	}

	@Override
	public void setTag(String tag) {
		markMutated();
		this.tag = tag;
	}

	@Override
	public void setPayload(byte[] payload) {
		markMutated();
		this.payload = payload;
	}
}

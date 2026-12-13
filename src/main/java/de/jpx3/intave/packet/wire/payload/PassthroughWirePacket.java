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
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

/** Play packet whose version-specific payload is forwarded intact. */
abstract class PassthroughWirePacket extends AbstractMutable implements Packet {
	static final StreamCodec<ByteBuf, ByteBuf, byte[]> PAYLOAD = StreamCodec.of(
		(output, bytes) -> output.writeBytes(bytes),
		input -> ByteBufStreamCodecs.bytes(input, input.readableBytes())
	);
	final byte[] payload;

	PassthroughWirePacket() {
		this(new byte[0]);
	}

	PassthroughWirePacket(byte[] payload) {
		this.payload = payload;
	}
}

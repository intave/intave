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

import java.util.Arrays;
import java.util.List;

public final class PayloadOutWirePacket {
	private PayloadOutWirePacket() {}

	public static List<Class<?>> registeredClasses() {
		return Arrays.asList(Protocol5.class, Protocol47.class);
	}

	static final class Protocol5 extends AbstractPayloadWirePacket implements MutablePayloadOutPacket {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC =
			StreamCodec.of((out, packet) -> packet.encode(out, true), Protocol5::new);

		Protocol5() { super("", new byte[0]); }
		private Protocol5(ByteBuf input) { super(input, true); }

		@Override public boolean appliesTo(int protocol) { return protocol == 5; }
	}

	static final class Protocol47 extends AbstractPayloadWirePacket implements MutablePayloadOutPacket {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC =
			StreamCodec.of((out, packet) -> packet.encode(out, false), Protocol47::new);

		Protocol47() { super("", new byte[0]); }
		private Protocol47(ByteBuf input) { super(input, false); }

		@Override public boolean appliesTo(int protocol) { return protocol >= 47; }
	}
}

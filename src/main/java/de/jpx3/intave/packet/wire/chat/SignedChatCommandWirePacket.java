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

package de.jpx3.intave.packet.wire.chat;

import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.mutable.MutableSignedChatCommandPacket;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.List;

public final class SignedChatCommandWirePacket {
	private SignedChatCommandWirePacket() {}

	public static List<Class<?>> registeredClasses() {
		return Arrays.asList(Protocol766.class, Protocol770.class);
	}

	static final class Protocol766 extends AbstractSignedChatCommand implements MutableSignedChatCommandPacket {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol766> STREAM_CODEC = codec(Protocol766::new, 32767);
		Protocol766() { super(4); }
		@Override public boolean appliesTo(int protocol) { return protocol >= 766 && protocol < 770; }
	}

	static final class Protocol770 extends AbstractSignedChatCommand implements MutableSignedChatCommandPacket {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol770> STREAM_CODEC = codec(Protocol770::new, 32767);
		Protocol770() { super(5); } // acknowledgement checksum
		@Override public boolean appliesTo(int protocol) { return protocol >= 770; }
	}
}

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
import de.jpx3.intave.packet.contract.mutable.MutableChatCommandPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.List;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;

public final class ChatCommandWirePacket {
	private ChatCommandWirePacket() {}

	public static List<Class<?>> registeredClasses() {
		return Arrays.asList(Protocol759.class, Protocol760.class, Protocol761.class, Protocol766.class);
	}

	static final class Protocol759 extends AbstractSignedChatCommand implements MutableChatCommandPacket {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol759> STREAM_CODEC = codec(Protocol759::new, 256);
		Protocol759() { super(1); } // signed preview
		@Override public boolean appliesTo(int protocol) { return protocol == 759; }
	}

	static final class Protocol760 extends AbstractSignedChatCommand implements MutableChatCommandPacket {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol760> STREAM_CODEC = codec(Protocol760::new, 256);
		Protocol760() { super(3); } // preview, previous messages, optional last received
		@Override public boolean appliesTo(int protocol) { return protocol == 760; }
	}

	static final class Protocol761 extends AbstractSignedChatCommand implements MutableChatCommandPacket {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol761> STREAM_CODEC = codec(Protocol761::new, 256);
		Protocol761() { super(4); } // offset and 20 acknowledgement bits
		@Override public boolean appliesTo(int protocol) { return protocol >= 761 && protocol < 766; }
	}

	static final class Protocol766 extends AbstractMutable implements MutableChatCommandPacket {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol766> STREAM_CODEC =
			VARINT_STRING.beforeAndAfter(Protocol766::new, Protocol766::text);

		private String command;

		Protocol766() {
			this("");
		}

		private Protocol766(String command) {
			this.command = command;
		}

		@Override public boolean appliesTo(int protocol) { return protocol >= 766; }
		@Override public String text() { return command; }
		@Override public void setText(String text) { command = text; markMutated(); }
	}
}

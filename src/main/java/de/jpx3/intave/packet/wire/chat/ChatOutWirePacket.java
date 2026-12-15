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
import de.jpx3.intave.packet.contract.immutable.ChatOutPacket;
import de.jpx3.intave.packet.contract.mutable.MutableChatOutPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.ChatComponent;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.*;
import static de.jpx3.intave.share.ChatComponent.JSON_CODEC;

public final class ChatOutWirePacket {
	private ChatOutWirePacket() {}

	public static List<Class<?>> registeredClasses() {
		return Arrays.asList(Protocol5.class, Protocol47.class, Protocol735.class, Protocol759.class);
	}

	abstract static class LegacyChat extends AbstractOutboundChat implements MutableChatOutPacket {
		int position;

		LegacyChat(ChatComponent message, int position) {
			super(message);
			this.position = position;
		}

		@Override public Channel channel() {
			if (position == 2) return Channel.ACTION_BAR;
			return position == 1 ? Channel.SYSTEM : Channel.CHAT;
		}

		@Override public void setChannel(Channel channel) {
			switch (channel) {
				case CHAT: position = 0; break;
				case SYSTEM: position = 1; break;
				case ACTION_BAR: position = 2; break;
			}
			markMutated();
		}
	}

	static final class Protocol5 extends LegacyChat {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC =
			ChatComponent.JSON_CODEC.beforeAndAfter(Protocol5::new, AbstractOutboundChat::message);

		Protocol5() { this(ChatComponent.legacy("")); }
		Protocol5(ChatComponent message) { super(message, 0); }
		@Override public boolean appliesTo(int protocol) { return protocol == 5; }
	}

	static final class Protocol47 extends LegacyChat {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC = StreamCodec.compound(
			JSON_CODEC, AbstractOutboundChat::message, UNSIGNED_BYTE, packet -> packet.position, Protocol47::new);

		Protocol47() { this(ChatComponent.legacy(""), 0); }
		Protocol47(ChatComponent message, int position) { super(message, position); }
		@Override public boolean appliesTo(int protocol) { return protocol >= 47 && protocol < 735; }
	}

	static final class Protocol735 extends LegacyChat {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol735> STREAM_CODEC = StreamCodec.compound(
			JSON_CODEC, AbstractOutboundChat::message, UNSIGNED_BYTE, packet -> packet.position, UUID, packet -> packet.sender, Protocol735::new);
		private final UUID sender;

		Protocol735() { this(ChatComponent.legacy(""), 0, new UUID(0, 0)); }
		Protocol735(ChatComponent message, int position, UUID sender) {
			super(message, position);
			this.sender = sender;
		}
		@Override public boolean appliesTo(int protocol) { return protocol >= 735 && protocol < 759; }
	}

	/** Preserve the complete signed player chat payload when delaying delivery. */
	static final class Protocol759 extends AbstractMutable implements ChatOutPacket {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol759> STREAM_CODEC = StreamCodec.of(
			(output, packet) -> output.writeBytes(packet.payload),
			input -> new Protocol759(bytes(input, input.readableBytes()))
		);
		private final byte[] payload;

		Protocol759() { this(new byte[0]); }
		private Protocol759(byte[] payload) { this.payload = payload; }
		@Override public boolean appliesTo(int protocol) { return protocol >= 759; }
	}
}

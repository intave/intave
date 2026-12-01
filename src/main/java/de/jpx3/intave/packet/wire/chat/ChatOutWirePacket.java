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
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.PacketContract;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.mutable.MutableChatOutPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.ChatComponent;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.*;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.contract.PacketType.Server.CHAT_OUT;
import static de.jpx3.intave.packet.contract.PacketType.Server.SET_ACTION_BAR_TEXT;
import static de.jpx3.intave.share.ChatComponent.JSON_CODEC;
import static de.jpx3.intave.share.ChatComponent.NBT_CODEC;

/** Clientbound player chat and the dedicated action-bar packet. */
public final class ChatOutWirePacket {
	private ChatOutWirePacket() {}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.asList(Protocol47.class, Protocol735.class, Protocol755.class, Protocol759.class, Protocol765.class));
	}

	abstract static class Base extends AbstractMutable implements MutableChatOutPacket {
		ChatComponent message;

		Base(ChatComponent message) { this.message = message; }

		@Override public List<String> linesJson() { return Collections.singletonList(message.json()); }

		@Override public void setLinesJson(List<String> lines) {
			if (lines.size() != 1) throw new IllegalArgumentException("Expected one chat component");
			setLineJson(lines.get(0));
		}

		@Override public void setLineJson(String json) {
			message = ChatComponent.json(json);
			markMutated();
		}
	}

	abstract static class LegacyChat extends Base {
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

		@Override public boolean appliesTo(ConnectionState state, PacketType type) { return state == PLAY && type == CHAT_OUT; }
	}

	static final class Protocol47 extends LegacyChat {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC = StreamCodec.compound(
			JSON_CODEC, packet -> packet.message, UNSIGNED_BYTE, packet -> packet.position, Protocol47::new);

		Protocol47() { this(ChatComponent.legacy(""), 0); }
		Protocol47(ChatComponent message, int position) { super(message, position); }
		@Override public boolean appliesTo(int protocol) { return protocol >= 47 && protocol < 735; }
	}

	static final class Protocol735 extends LegacyChat {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol735> STREAM_CODEC = StreamCodec.compound(
			JSON_CODEC, packet -> packet.message, UNSIGNED_BYTE, packet -> packet.position, UUID, packet -> packet.sender, Protocol735::new);
		private final UUID sender;

		Protocol735() { this(ChatComponent.legacy(""), 0, new UUID(0, 0)); }
		Protocol735(ChatComponent message, int position, UUID sender) {
			super(message, position);
			this.sender = sender;
		}
		@Override public boolean appliesTo(int protocol) { return protocol >= 735 && protocol < 759; }
	}

	abstract static class ActionBarText extends Base {
		ActionBarText(ChatComponent message) { super(message); }
		@Override public Channel channel() { return Channel.ACTION_BAR; }
		@Override public void setChannel(Channel channel) {
			if (channel != Channel.ACTION_BAR) throw new IllegalArgumentException("Dedicated action bar has a fixed channel");
		}
		@Override public boolean appliesTo(ConnectionState state, PacketType type) { return state == PLAY && type == SET_ACTION_BAR_TEXT; }
	}

	static final class Protocol755 extends ActionBarText {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol755> STREAM_CODEC = JSON_CODEC.beforeAndAfter(Protocol755::new, packet -> packet.message);
		Protocol755() { this(ChatComponent.legacy("")); }
		Protocol755(ChatComponent message) { super(message); }
		@Override public boolean appliesTo(int protocol) { return protocol >= 755 && protocol < 765; }
	}

	/** Preserve the complete signed player chat payload when delaying delivery. */
	static final class Protocol759 extends AbstractMutable implements PacketContract {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol759> STREAM_CODEC = StreamCodec.of(
			(output, packet) -> output.writeBytes(packet.payload),
			input -> new Protocol759(bytes(input, input.readableBytes()))
		);
		private final byte[] payload;

		Protocol759() { this(new byte[0]); }
		private Protocol759(byte[] payload) { this.payload = payload; }
		@Override public boolean appliesTo(ConnectionState state, PacketType type) { return state == PLAY && type == CHAT_OUT; }
		@Override public boolean appliesTo(int protocol) { return protocol >= 759; }
	}

	static final class Protocol765 extends ActionBarText {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol765> STREAM_CODEC = NBT_CODEC.beforeAndAfter(Protocol765::new, packet -> packet.message);
		Protocol765() { this(ChatComponent.legacy("")); }
		Protocol765(ChatComponent message) { super(message); }
		@Override public boolean appliesTo(int protocol) { return protocol >= 765; }
	}
}

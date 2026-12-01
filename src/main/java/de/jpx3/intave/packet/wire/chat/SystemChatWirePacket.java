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
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.ChatOutPacket;
import de.jpx3.intave.share.ChatComponent;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.BOOLEAN;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.share.ChatComponent.JSON_CODEC;
import static de.jpx3.intave.share.ChatComponent.NBT_CODEC;

public final class SystemChatWirePacket {
	private SystemChatWirePacket() {}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.asList(Protocol759.class, Protocol760.class, Protocol765.class));
	}

	abstract static class Base implements ChatOutPacket {
		final ChatComponent message;
		final boolean overlay;

		Base(ChatComponent message, boolean overlay) {
			this.message = message;
			this.overlay = overlay;
		}
		@Override public List<String> linesJson() { return Collections.singletonList(message.json()); }
		@Override public Channel channel() { return overlay ? Channel.ACTION_BAR : Channel.SYSTEM; }
		@Override public boolean appliesTo(ConnectionState state, PacketType type) {
			return state == ConnectionState.PLAY && type == PacketType.Server.SYSTEM_CHAT;
		}
	}

	static final class Protocol759 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol759> STREAM_CODEC = StreamCodec.compound(
			JSON_CODEC, packet -> packet.message, VARINT, packet -> packet.position, Protocol759::new);
		private final int position;

		Protocol759() { this(ChatComponent.legacy(""), 1); }
		Protocol759(ChatComponent message, int position) {
			super(message, position == 2);
			this.position = position;
		}
		@Override public boolean appliesTo(int protocol) { return protocol == 759; }
	}

	static final class Protocol760 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol760> STREAM_CODEC = StreamCodec.compound(
			JSON_CODEC, packet -> packet.message, BOOLEAN, packet -> packet.overlay, Protocol760::new);
		Protocol760() { this(ChatComponent.legacy(""), false); }
		Protocol760(ChatComponent message, boolean overlay) { super(message, overlay); }
		@Override public boolean appliesTo(int protocol) { return protocol >= 760 && protocol < 765; }
	}

	static final class Protocol765 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol765> STREAM_CODEC = StreamCodec.compound(
			NBT_CODEC, packet -> packet.message, BOOLEAN, packet -> packet.overlay, Protocol765::new);
		Protocol765() { this(ChatComponent.legacy(""), false); }
		Protocol765(ChatComponent message, boolean overlay) { super(message, overlay); }
		@Override public boolean appliesTo(int protocol) { return protocol >= 765; }
	}
}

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
import de.jpx3.intave.packet.contract.immutable.SystemChatPacket;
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

	abstract static class Base extends AbstractOutboundChat implements SystemChatPacket {
		int position;

		Base(ChatComponent message, int position) {
			super(message);
			this.position = position;
		}
		@Override public Channel channel() { return position == 2 ? Channel.ACTION_BAR : Channel.SYSTEM; }
		@Override public void setChannel(Channel channel) {
			if (channel != Channel.SYSTEM && channel != Channel.ACTION_BAR) {
				throw new IllegalArgumentException("Expected system chat or action bar");
			}
			position = channel == Channel.ACTION_BAR ? 2 : 1;
			markMutated();
		}
	}

	static final class Protocol759 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol759> STREAM_CODEC = StreamCodec.compound(
			JSON_CODEC, Base::message, VARINT, packet -> packet.position, Protocol759::new);

		Protocol759() { this(ChatComponent.legacy(""), 1); }
		Protocol759(ChatComponent message, int position) { super(message, position); }
		@Override public boolean appliesTo(int protocol) { return protocol == 759; }
	}

	static final class Protocol760 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol760> STREAM_CODEC = StreamCodec.compound(
			JSON_CODEC, Base::message, BOOLEAN, Base::isActionBar, Protocol760::new);
		Protocol760() { this(ChatComponent.legacy(""), false); }
		Protocol760(ChatComponent message, boolean overlay) { super(message, overlay ? 2 : 1); }
		@Override public boolean appliesTo(int protocol) { return protocol >= 760 && protocol < 765; }
	}

	static final class Protocol765 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol765> STREAM_CODEC = StreamCodec.compound(
			NBT_CODEC, Base::message, BOOLEAN, Base::isActionBar, Protocol765::new);
		Protocol765() { this(ChatComponent.legacy(""), false); }
		Protocol765(ChatComponent message, boolean overlay) { super(message, overlay ? 2 : 1); }
		@Override public boolean appliesTo(int protocol) { return protocol >= 765; }
	}
}

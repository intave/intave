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
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.share.ChatComponent;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import static de.jpx3.intave.packet.contract.PacketType.Server.SET_TITLE_TEXT;

/** Creates the title operation for the recipient's wire protocol. */
public final class TitleWirePacket {
	private TitleWirePacket() {}

	public static List<Class<?>> registeredClasses() {
		return Arrays.asList(Protocol755.class, Protocol765.class);
	}

	public static Packet title(int protocol, ChatComponent text) {
		Objects.requireNonNull(text, "title text");
		if (protocol < 755) {
			return LegacyTitleWirePacket.create(protocol, LegacyTitleAction.TITLE, text, null);
		}
		return protocol < 765 ? new Protocol755(text) : new Protocol765(text);
	}

	public static Packet subtitle(int protocol, ChatComponent text) {
		Objects.requireNonNull(text, "subtitle text");
		if (protocol < 755) {
			return LegacyTitleWirePacket.create(protocol, LegacyTitleAction.SUBTITLE, text, null);
		}
		return SubtitleWirePacket.create(protocol, text);
	}

	public static Packet animation(int protocol, int fadeIn, int stay, int fadeOut) {
		TitleAnimationWirePacket times = new TitleAnimationWirePacket(fadeIn, stay, fadeOut);
		return protocol < 755 ? LegacyTitleWirePacket.create(protocol, LegacyTitleAction.TIMES, null, times) : times;
	}

	public static Packet clear(int protocol, boolean resetTimes) {
		return protocol < 755 ? LegacyTitleWirePacket.create(protocol, resetTimes ? LegacyTitleAction.RESET : LegacyTitleAction.CLEAR, null, null)
			: new ClearTitlesWirePacket(resetTimes);
	}

	abstract static class Base implements Packet {
		final ChatComponent text;

		Base(ChatComponent text) { this.text = text; }
	}

	static final class Protocol755 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol755> STREAM_CODEC =
			ChatComponent.JSON_CODEC.beforeAndAfter(Protocol755::new, packet -> packet.text);
		Protocol755() { this(ChatComponent.legacy("")); }
		Protocol755(ChatComponent text) { super(text); }
		@Override public Server type() { return SET_TITLE_TEXT; }
		@Override public boolean appliesTo(int protocol) { return protocol >= 755 && protocol < 765; }
	}

	static final class Protocol765 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol765> STREAM_CODEC =
			ChatComponent.NBT_CODEC.beforeAndAfter(Protocol765::new, packet -> packet.text);
		Protocol765() { this(ChatComponent.legacy("")); }
		Protocol765(ChatComponent text) { super(text); }
		@Override public Server type() { return SET_TITLE_TEXT; }
		@Override public boolean appliesTo(int protocol) { return protocol >= 765; }
	}
}

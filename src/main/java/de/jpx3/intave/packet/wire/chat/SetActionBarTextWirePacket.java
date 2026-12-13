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
import de.jpx3.intave.packet.contract.mutable.MutableSetActionBarTextPacket;
import de.jpx3.intave.share.ChatComponent;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.List;

import static de.jpx3.intave.share.ChatComponent.JSON_CODEC;
import static de.jpx3.intave.share.ChatComponent.NBT_CODEC;

public final class SetActionBarTextWirePacket {
	private SetActionBarTextWirePacket() {}

	public static List<Class<?>> registeredClasses() {
		return Arrays.asList(Protocol755.class, Protocol765.class);
	}

	static final class Protocol755 extends AbstractOutboundChat implements MutableSetActionBarTextPacket {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol755> STREAM_CODEC = JSON_CODEC.beforeAndAfter(Protocol755::new, AbstractOutboundChat::message);
		Protocol755() { this(ChatComponent.legacy("")); }
		Protocol755(ChatComponent message) { super(message); }
		@Override public boolean appliesTo(int protocol) { return protocol >= 755 && protocol < 765; }
	}

	static final class Protocol765 extends AbstractOutboundChat implements MutableSetActionBarTextPacket {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol765> STREAM_CODEC = NBT_CODEC.beforeAndAfter(Protocol765::new, AbstractOutboundChat::message);
		Protocol765() { this(ChatComponent.legacy("")); }
		Protocol765(ChatComponent message) { super(message); }
		@Override public boolean appliesTo(int protocol) { return protocol >= 765; }
	}
}

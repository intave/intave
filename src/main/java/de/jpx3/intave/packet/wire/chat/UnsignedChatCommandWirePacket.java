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
import de.jpx3.intave.packet.contract.mutable.MutableChatCommandPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;

public final class UnsignedChatCommandWirePacket extends AbstractMutable implements MutableChatCommandPacket {
	public static final StreamCodec<ByteBuf, ByteBuf, UnsignedChatCommandWirePacket> STREAM_CODEC =
		VARINT_STRING.beforeAndAfter(UnsignedChatCommandWirePacket::new, UnsignedChatCommandWirePacket::text);

	private String command;

	public UnsignedChatCommandWirePacket() {
		this("");
	}

	private UnsignedChatCommandWirePacket(String command) {
		this.command = command;
	}

	@Override public boolean appliesTo(ConnectionState state, PacketType type) {
		return state == ConnectionState.PLAY && type == PacketType.Client.CHAT_COMMAND;
	}

	@Override public boolean appliesTo(int protocol) { return protocol >= 766; }
	@Override public String text() { return command; }
	@Override public void setText(String text) { command = text; markMutated(); }
}

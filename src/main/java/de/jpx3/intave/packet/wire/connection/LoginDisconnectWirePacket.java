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

package de.jpx3.intave.packet.wire.connection;

import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.share.ChatComponent;
import io.netty.buffer.ByteBuf;

public final class LoginDisconnectWirePacket extends DisconnectWirePacket.Base {
	static final StreamCodec<ByteBuf, ByteBuf, LoginDisconnectWirePacket> STREAM_CODEC =
		ChatComponent.JSON_CODEC.beforeAndAfter(LoginDisconnectWirePacket::new, LoginDisconnectWirePacket::reason);

	public LoginDisconnectWirePacket() {}

	private LoginDisconnectWirePacket(ChatComponent reason) {
		super(reason);
	}

	@Override
	public boolean appliesTo(ConnectionState state, PacketType type) {
		return state == ConnectionState.LOGIN && type == PacketType.Server.DISCONNECT;
	}

	@Override
	public boolean appliesTo(int protocol) {
		return protocol >= 47;
	}
}

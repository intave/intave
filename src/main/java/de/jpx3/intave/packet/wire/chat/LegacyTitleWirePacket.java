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
import de.jpx3.intave.packet.contract.immutable.ActionBarPacket;
import io.netty.buffer.ByteBuf;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;

/** From 1.11 to 1.16 the title action selects the destination. Preserve its action-specific payload. */
public final class LegacyTitleWirePacket implements ActionBarPacket {
	public static final StreamCodec<ByteBuf, ByteBuf, LegacyTitleWirePacket> STREAM_CODEC = StreamCodec.of(
		(out, packet) -> {
			VARINT.encode(out, packet.action);
			out.writeBytes(packet.payload);
		},
		in -> {
			int action = VARINT.decode(in);
			byte[] payload = new byte[in.readableBytes()];
			in.readBytes(payload);
			return new LegacyTitleWirePacket(action, payload);
		}
	);
	private final int action;
	private final byte[] payload;

	public LegacyTitleWirePacket() { this(4, new byte[0]); } // CLEAR
	private LegacyTitleWirePacket(int action, byte[] payload) {
		this.action = action;
		this.payload = payload;
	}
	@Override public boolean isActionBar() { return action == 2; }
	@Override public boolean appliesTo(ConnectionState state, PacketType type) {
		return state == ConnectionState.PLAY && type == PacketType.Server.TITLE;
	}
	@Override public boolean appliesTo(int protocol) { return protocol >= 315 && protocol < 755; }
}

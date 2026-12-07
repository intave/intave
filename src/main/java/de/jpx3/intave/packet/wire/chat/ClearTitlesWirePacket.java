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
import de.jpx3.intave.packet.contract.PacketType;
import io.netty.buffer.ByteBuf;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.BOOLEAN;

public final class ClearTitlesWirePacket implements Packet {
	public static final StreamCodec<ByteBuf, ByteBuf, ClearTitlesWirePacket> STREAM_CODEC =
		BOOLEAN.beforeAndAfter(ClearTitlesWirePacket::new, packet -> packet.resetTimes);

	private final boolean resetTimes;

	public ClearTitlesWirePacket() {
		this(false);
	}

	public ClearTitlesWirePacket(boolean resetTimes) {
		this.resetTimes = resetTimes;
	}

	@Override
	public PacketType type() {
		return PacketType.Server.CLEAR_TITLES;
	}

	@Override
	public boolean appliesTo(int protocol) {
		return protocol >= 755;
	}
}

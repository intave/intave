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

import static de.jpx3.intave.codec.ByteBufStreamCodecs.INTEGER;

public final class TitleAnimationWirePacket implements Packet {
	public static final StreamCodec<ByteBuf, ByteBuf, TitleAnimationWirePacket> STREAM_CODEC = StreamCodec.compound(
		INTEGER, packet -> packet.fadeIn, INTEGER, packet -> packet.stay, INTEGER, packet -> packet.fadeOut,
		TitleAnimationWirePacket::new
	);
	private final int fadeIn;
	private final int stay;
	private final int fadeOut;

	public TitleAnimationWirePacket() {
		this(10, 70, 20);
	}

	public TitleAnimationWirePacket(int fadeIn, int stay, int fadeOut) {
		this.fadeIn = fadeIn;
		this.stay = stay;
		this.fadeOut = fadeOut;
	}

	@Override
	public PacketType type() {
		return PacketType.Server.SET_TITLES_ANIMATION;
	}

	@Override
	public boolean appliesTo(int protocol) {
		return protocol >= 755;
	}
}

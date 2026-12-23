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

package de.jpx3.intave.packet.wire.entity;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.immutable.SpectatorActionPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

import java.util.OptionalInt;

public final class SpectatorActionWirePacket extends AbstractMutable implements SpectatorActionPacket {
	public static final StreamCodec<ByteBuf, ByteBuf, SpectatorActionWirePacket> STREAM_CODEC =
		ByteBufStreamCodecs.VARINT.beforeAndAfter(
			value -> new SpectatorActionWirePacket(value == 0 ? OptionalInt.empty() : OptionalInt.of(value - 1)),
			packet -> packet.spectateEntityId.orElse(-1) + 1
		);

	private final OptionalInt spectateEntityId;

	public SpectatorActionWirePacket() {
		this(OptionalInt.empty());
	}

	public SpectatorActionWirePacket(OptionalInt spectateEntityId) {
		this.spectateEntityId = spectateEntityId;
	}

	@Override
	public OptionalInt spectateEntityId() {
		return spectateEntityId;
	}

	@Override
	public boolean appliesTo(int protocolVersion) {
		return protocolVersion >= 776;
	}
}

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
import de.jpx3.intave.packet.contract.immutable.SpectatePacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

import java.util.UUID;

public final class SpectateWirePacket extends AbstractMutable implements SpectatePacket {
	public static final StreamCodec<ByteBuf, ByteBuf, SpectateWirePacket> STREAM_CODEC =
		ByteBufStreamCodecs.UUID.beforeAndAfter(SpectateWirePacket::new, SpectateWirePacket::targetId);

	private final UUID targetId;

	public SpectateWirePacket() {
		this(new UUID(0L, 0L));
	}

	public SpectateWirePacket(UUID targetId) {
		this.targetId = targetId;
	}

	@Override
	public UUID targetId() {
		return targetId;
	}

	@Override
	public boolean appliesTo(int protocolVersion) {
		return protocolVersion >= 47;
	}
}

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
import de.jpx3.intave.packet.contract.immutable.SpectateEntityPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

public final class SpectateEntityWirePacket extends AbstractMutable implements SpectateEntityPacket {
	public static final StreamCodec<ByteBuf, ByteBuf, SpectateEntityWirePacket> STREAM_CODEC =
		ByteBufStreamCodecs.VARINT.beforeAndAfter(SpectateEntityWirePacket::new, SpectateEntityWirePacket::entityId);

	private final int entityId;

	public SpectateEntityWirePacket() {
		this(0);
	}

	public SpectateEntityWirePacket(int entityId) {
		this.entityId = entityId;
	}

	@Override
	public int entityId() {
		return entityId;
	}

	@Override
	public boolean appliesTo(int protocolVersion) {
		return protocolVersion == 775;
	}
}

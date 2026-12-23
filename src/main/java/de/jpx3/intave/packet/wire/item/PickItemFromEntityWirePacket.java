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

package de.jpx3.intave.packet.wire.item;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.immutable.PickItemFromEntityPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

public final class PickItemFromEntityWirePacket extends AbstractMutable implements PickItemFromEntityPacket {
	public static final StreamCodec<ByteBuf, ByteBuf, PickItemFromEntityWirePacket> STREAM_CODEC =
		StreamCodec.compound(
			ByteBufStreamCodecs.VARINT, PickItemFromEntityWirePacket::entityId,
			ByteBufStreamCodecs.BOOLEAN, PickItemFromEntityWirePacket::includeData,
			PickItemFromEntityWirePacket::new
		);

	private final int entityId;
	private final boolean includeData;

	public PickItemFromEntityWirePacket() {
		this(0, false);
	}

	public PickItemFromEntityWirePacket(int entityId, boolean includeData) {
		this.entityId = entityId;
		this.includeData = includeData;
	}

	@Override
	public int entityId() {
		return entityId;
	}

	@Override
	public boolean includeData() {
		return includeData;
	}

	@Override
	public boolean appliesTo(int protocolVersion) {
		return protocolVersion >= 769;
	}
}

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
import de.jpx3.intave.packet.contract.immutable.PickItemFromBlockPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.BlockPosition;
import io.netty.buffer.ByteBuf;

public final class PickItemFromBlockWirePacket extends AbstractMutable implements PickItemFromBlockPacket {
	public static final StreamCodec<ByteBuf, ByteBuf, PickItemFromBlockWirePacket> STREAM_CODEC =
		StreamCodec.compound(
			BlockPosition.WIRE_STREAM_CODEC, PickItemFromBlockWirePacket::blockPosition,
			ByteBufStreamCodecs.BOOLEAN, PickItemFromBlockWirePacket::includeData,
			PickItemFromBlockWirePacket::new
		);

	private final BlockPosition blockPosition;
	private final boolean includeData;

	public PickItemFromBlockWirePacket() {
		this(BlockPosition.ORIGIN, false);
	}

	public PickItemFromBlockWirePacket(BlockPosition blockPosition, boolean includeData) {
		this.blockPosition = blockPosition;
		this.includeData = includeData;
	}

	@Override
	public BlockPosition blockPosition() {
		return blockPosition;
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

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

package de.jpx3.intave.packet.wire.window;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.PacketType;
import io.netty.buffer.ByteBuf;

public final class TransactionAckWirePacket extends AbstractTransactionWirePacket {
	public static final StreamCodec<ByteBuf, ByteBuf, TransactionAckWirePacket> STREAM_CODEC =
		StreamCodec.compound(
			ByteBufStreamCodecs.UNSIGNED_BYTE, TransactionAckWirePacket::containerId,
			ByteBufStreamCodecs.SHORT, TransactionAckWirePacket::actionNumber,
			ByteBufStreamCodecs.BOOLEAN, TransactionAckWirePacket::accepted,
			TransactionAckWirePacket::new
		);

	public TransactionAckWirePacket() {
	}

	public TransactionAckWirePacket(int containerId, short actionNumber, boolean accepted) {
		super(containerId, actionNumber, accepted);
	}

	@Override
	public PacketType type() {
		return PacketType.Client.TRANSACTION_IN;
	}

	@Override
	public boolean appliesTo(int protocolVersion) {
		return protocolVersion >= 47 && protocolVersion < 755;
	}
}

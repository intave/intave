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
import de.jpx3.intave.packet.contract.immutable.TransactionOutPacket;
import io.netty.buffer.ByteBuf;

public final class TransactionWirePacket extends AbstractTransactionWirePacket implements TransactionOutPacket {
	public static final StreamCodec<ByteBuf, ByteBuf, TransactionWirePacket> STREAM_CODEC =
		StreamCodec.compound(
			ByteBufStreamCodecs.UNSIGNED_BYTE, TransactionWirePacket::containerId,
			ByteBufStreamCodecs.SHORT, TransactionWirePacket::actionNumber,
			ByteBufStreamCodecs.BOOLEAN, TransactionWirePacket::accepted,
			TransactionWirePacket::new
		);

	public TransactionWirePacket() {}

	public TransactionWirePacket(int containerId, short actionNumber, boolean accepted) {
		super(containerId, actionNumber, accepted);
	}

	@Override
	public boolean appliesTo(int protocolVersion) {
		return (protocolVersion == 5 || protocolVersion >= 47) && protocolVersion < 755;
	}

	public static TransactionWirePacket responsePrompting(short actionNumber) {
		return new TransactionWirePacket(0, actionNumber, false);
	}
}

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

package de.jpx3.intave.module.feedback.key;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.immutable.TransactionInPacket;
import de.jpx3.intave.packet.contract.immutable.TransactionOutPacket;
import de.jpx3.intave.packet.wire.window.TransactionWirePacket;
import de.jpx3.intave.user.User;

import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_7_10;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_8;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_17;

public final class TransactionKeyGenerator extends ShortKeyGenerator {
	@Override
	public TransactionOutPacket packetFor(User user, long key) {
		return TransactionWirePacket.responsePrompting((short) key);
	}

	@Override
	public @Nullable Long keyFromPacket(Packet packet) {
		if (packet instanceof TransactionInPacket) {
			TransactionInPacket reply = (TransactionInPacket) packet;
			return reply.isResponse() ? (long) reply.actionNumber() : null;
		}
		if (packet instanceof TransactionOutPacket) {
			TransactionOutPacket request = (TransactionOutPacket) packet;
			return request.isResponsePrompting() ? (long) request.actionNumber() : null;
		}
		return null;
	}

	@Override
	public boolean supportedOn(int protocolVersion) {
		return protocolVersion == VER_1_7_10 || protocolVersion >= VER_1_8 && protocolVersion < VER_1_17;
	}

	@Override
	public int weight() {
		return 100;
	}
}

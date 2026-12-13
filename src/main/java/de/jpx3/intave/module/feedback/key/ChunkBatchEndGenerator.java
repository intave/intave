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

import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.immutable.ChunkBatchFinishedPacket;
import de.jpx3.intave.packet.contract.immutable.ChunkBatchReceivedPacket;
import de.jpx3.intave.packet.wire.chunk.ChunkBatchFinishedWirePacket;
import de.jpx3.intave.user.User;

public final class ChunkBatchEndGenerator implements KeyGenerator {
	private final static long INTERNAL_ID = 123456789L;

	@Override
	public long next(User user, long lastKey) {
		return INTERNAL_ID;
	}

	@Override
	public Packet packetFor(User user, long key) {
		return new ChunkBatchFinishedWirePacket(0);
	}

	@Override
	public Long keyFromPacket(Packet packet) {
		if (packet instanceof ChunkBatchFinishedPacket) {
			return INTERNAL_ID;
		} else if (packet instanceof ChunkBatchReceivedPacket) {
			return INTERNAL_ID;
		}
		return null;
	}

	@Override
	public boolean supportedOn(int protocolVersion) {
		return protocolVersion >= 764;
	}

	@Override
	public int weight() {
		return 5;
	}
}

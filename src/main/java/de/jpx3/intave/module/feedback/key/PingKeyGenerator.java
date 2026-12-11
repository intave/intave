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
import de.jpx3.intave.packet.contract.immutable.PingPacket;
import de.jpx3.intave.packet.contract.immutable.PingOrPong;
import de.jpx3.intave.packet.wire.connection.PingWirePacket;
import de.jpx3.intave.user.User;

import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_17;

public final class PingKeyGenerator extends ShortKeyGenerator {
	@Override
	public PingPacket packetFor(User user, long key) {
		return new PingWirePacket((short) key);
	}

	@Override
	public @Nullable Long keyFromPacket(Packet packet) {
		int id;
		if (packet instanceof PingOrPong) {
			id = ((PingOrPong) packet).id();
		} else {
			return null;
		}
		return id >= Short.MIN_VALUE && id <= Short.MAX_VALUE ? (long) id : null;
	}

	@Override
	public boolean supportedOn(int protocolVersion) {
		return protocolVersion >= VER_1_17;
	}

	@Override
	public int weight() {
		return 100;
	}
}

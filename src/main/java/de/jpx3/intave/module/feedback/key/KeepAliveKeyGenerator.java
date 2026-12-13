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
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.packet.contract.mutable.MutableKeepAliveOutPacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.connection.PingWirePacket;
import de.jpx3.intave.user.User;

import static de.jpx3.intave.module.feedback.FeedbackSender.PING_MASK;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_17;

public final class KeepAliveKeyGenerator extends ShortKeyGenerator {
	@Override
	public Packet packetFor(User user, long key) {
		MutableKeepAliveOutPacket packet = WirePackets.createPlayPacket(PacketType.Server.KEEP_ALIVE_OUT, user.protocolVersion());
		packet.setId(key);
		return packet;
	}

	@Override
	public @Nullable Long keyFromPacket(Packet packet) {
		if (packet instanceof KeepAlive) {
			return ((KeepAlive) packet).id();
		}
		return null;
	}

	@Override
	public boolean supportedOn(int protocolVersion) {
		return protocolVersion >= 762; // since we can bundle them
	}

	@Override
	public boolean requiresInBundle() {
		return true;
	}

	@Override
	public int weight() {
		return 25;
	}
}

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

package de.jpx3.intave.packet.contract.mutable;

import de.jpx3.intave.packet.contract.PacketContract;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.TypedPacketContract;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.registry.PacketTypeRegistries;

import java.util.List;
import java.util.UUID;

import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.contract.PacketType.Server.PLAYER_INFO;
import static de.jpx3.intave.packet.contract.PacketType.Server.PLAYER_INFO_REMOVE;

public interface MutablePlayerListRemoval extends PacketContract, Mutable {
	void setRemovedPlayerIds(List<UUID> ids);

	static TypedPacketContract create(int protocol, List<UUID> ids) {
		Server type = PacketTypeRegistries.clientbound().packetIds(PLAY, protocol)
			.containsKey(PLAYER_INFO_REMOVE) ? PLAYER_INFO_REMOVE : PLAYER_INFO;
		MutablePlayerListRemoval packet = WirePackets.createPlayPacket(type, protocol);
		packet.setRemovedPlayerIds(ids);
		return packet.typedTo(type);
	}
}

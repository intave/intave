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

package de.jpx3.intave.packet.contract.immutable;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;

import static de.jpx3.intave.packet.ConnectionState.CONFIGURATION;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.contract.PacketType.Client.RESOURCE_PACK_STATUS;

public interface ResourcePackStatusPacket extends Packet, ResourcePackId {
	int SUCCESSFULLY_LOADED = 0;
	int DECLINED = 1;
	int FAILED_DOWNLOAD = 2;
	int ACCEPTED = 3;
	int INVALID_URL = 5;

	@Nullable
	String hash();

	int action();

	@Override
	default PacketType type() {
		return RESOURCE_PACK_STATUS;
	}

	@Override
	default boolean appliesTo(ConnectionState state) {
		return state == CONFIGURATION || state == PLAY;
	}
}

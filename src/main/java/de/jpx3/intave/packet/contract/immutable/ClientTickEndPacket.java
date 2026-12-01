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

import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.PacketType;

public interface ClientTickEndPacket extends OncePerTick {
	int FIRST_PROTOCOL = 768;

	@Override
	default boolean countsAsClientTick(int clientProtocol) {
		return clientProtocol >= FIRST_PROTOCOL;
	}

	@Override
	default boolean appliesTo(ConnectionState state, PacketType type) {
		return state == ConnectionState.PLAY && type == PacketType.Client.CLIENT_TICK_END;
	}
}

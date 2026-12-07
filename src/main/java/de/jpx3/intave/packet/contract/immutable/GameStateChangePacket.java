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
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.share.GameStateChangeType;

import static de.jpx3.intave.packet.contract.PacketType.Server.GAME_STATE_CHANGE;

public interface GameStateChangePacket extends Packet {
	@Nullable
	GameStateChangeType gameStateChangeType();

	float value();

	default boolean hasGameStateChangeType() {
		return gameStateChangeType() != null;
	}

	@Override
	default PacketType type() {
		return GAME_STATE_CHANGE;
	}
}

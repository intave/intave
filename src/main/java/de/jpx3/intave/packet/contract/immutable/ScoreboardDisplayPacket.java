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

import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;

import static de.jpx3.intave.packet.contract.PacketType.Server.SCOREBOARD_DISPLAY_OBJECTIVE;

public interface ScoreboardDisplayPacket extends Packet, ObjectiveAddressed {
	String displaySlot();

	default boolean clearsDisplaySlot() {
		return objectiveName() == null;
	}

	@Override
	default PacketType type() {
		return SCOREBOARD_DISPLAY_OBJECTIVE;
	}
}

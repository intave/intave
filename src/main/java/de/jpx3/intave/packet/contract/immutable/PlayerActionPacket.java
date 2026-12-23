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
import de.jpx3.intave.share.PlayerAction;

import static de.jpx3.intave.packet.contract.PacketType.Client.ENTITY_ACTION_IN;

public interface PlayerActionPacket extends Packet {
	PlayerAction playerAction();

	/** Charge sent with START_RIDING_JUMP. */
	default int jumpCharge() {
		return 0;
	}

	@Override
	default PacketType type() {
		return ENTITY_ACTION_IN;
	}
}

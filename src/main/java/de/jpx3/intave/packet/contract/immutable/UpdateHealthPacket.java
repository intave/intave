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

import static de.jpx3.intave.packet.contract.PacketType.Server.UPDATE_HEALTH;

public interface UpdateHealthPacket extends Packet {
	float health();

	int foodLevel();

	float saturation();

	@Override
	default PacketType type() {
		return UPDATE_HEALTH;
	}
}

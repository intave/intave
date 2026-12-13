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

import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_EFFECT;

public interface EntityEffectPacket extends Packet, EffectAddressed {
	@Override
	default PacketType type() {
		return ENTITY_EFFECT;
	}

	int effectAmplifier();

	int effectDuration();

	boolean ambient(int protocolVersion);

	default boolean infinite() {
		return effectDuration() == -1;
	}
}

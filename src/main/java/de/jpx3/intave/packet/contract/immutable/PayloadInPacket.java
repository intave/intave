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
import de.jpx3.intave.packet.contract.PacketContract;
import de.jpx3.intave.packet.contract.PacketType;

import java.util.Optional;

import static de.jpx3.intave.packet.ConnectionState.CONFIGURATION;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.contract.PacketType.Client.CUSTOM_PAYLOAD_IN;

public interface PayloadInPacket extends PacketContract {
	String tag();

	/** Exposes the live bytes for mutation. Observers should use {@link #copyPayload()}. */
	byte[] payload();

	byte[] copyPayload();

	Optional<String> clientBrand();

	@Override
	default boolean appliesTo(ConnectionState state, PacketType packetType) {
		return (state == CONFIGURATION || state == PLAY)
			&& packetType == CUSTOM_PAYLOAD_IN;
	}
}

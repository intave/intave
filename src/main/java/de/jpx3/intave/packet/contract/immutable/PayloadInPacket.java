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
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static de.jpx3.intave.packet.ConnectionState.CONFIGURATION;
import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.contract.PacketType.Client.CUSTOM_PAYLOAD_IN;

public interface PayloadInPacket extends Packet, CustomPayload {
	/** Exposes the live bytes for mutation. Observers should use {@link #copyPayload()}. */
	byte[] payload();

	Optional<String> clientBrand();

	Optional<ChannelRegistration> channelRegistration();

	final class ChannelRegistration {
		private final boolean register;
		private final List<String> names;

		public ChannelRegistration(boolean register, List<String> names) {
			this.register = register;
			this.names = Collections.unmodifiableList(names);
		}

		public boolean register() { return register; }
		public List<String> names() { return names; }
	}

	@Override
	default PacketType type() {
		return CUSTOM_PAYLOAD_IN;
	}

	@Override
	default boolean appliesTo(ConnectionState state) {
		return state == CONFIGURATION || state == PLAY;
	}
}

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

import java.util.List;

import static de.jpx3.intave.packet.contract.PacketType.Server.TAB_COMPLETE_OUT;

public interface TabCompleteResponsePacket extends Packet {
	int transactionId();

	List<String> suggestions();

	/** Start of the Brigadier replacement range, or -1 for legacy string arrays. */
	default int replacementStart() { return -1; }

	default int replacementLength() { return -1; }

	@Override
	default PacketType type() {
		return TAB_COMPLETE_OUT;
	}
}

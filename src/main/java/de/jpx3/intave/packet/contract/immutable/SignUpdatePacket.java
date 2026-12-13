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

public interface SignUpdatePacket extends Packet, BlockAddressed {
	/** Four wire strings: JSON components in 1.8, plain text since 1.9. */
	List<String> lines();

	boolean frontText();

	@Override
	default PacketType type() {
		return PacketType.Client.UPDATE_SIGN;
	}
}

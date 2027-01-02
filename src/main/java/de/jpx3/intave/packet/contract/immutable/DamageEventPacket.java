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
import de.jpx3.intave.share.Position;

public interface DamageEventPacket extends Packet, SingleEntityAddressed {
	int sourceTypeId();

	/** The responsible entity, or -1 if absent. */
	int sourceCauseId();

	/** The direct source (e.g. an arrow), or -1 if absent. */
	int sourceDirectId();

	@Nullable
	Position sourcePosition();

	@Override
	default PacketType type() {
		return PacketType.Server.DAMAGE_EVENT;
	}
}

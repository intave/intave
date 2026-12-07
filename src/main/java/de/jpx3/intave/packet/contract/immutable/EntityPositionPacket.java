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
import de.jpx3.intave.share.Position;

import java.util.function.UnaryOperator;

public interface EntityPositionPacket extends Packet, SingleEntityAddressed, Positioned {
	default Position absolutePosition(Position base) {
		return position().immutable();
	}

	/** Captures this update so it can be applied once the starting position is known. */
	default UnaryOperator<Position> snapshotPositionUpdate() {
		Position target = absolutePosition(Position.immutableEmpty());
		return base -> target;
	}

	@Override
	default boolean hasPosition() {
		return true;
	}
}

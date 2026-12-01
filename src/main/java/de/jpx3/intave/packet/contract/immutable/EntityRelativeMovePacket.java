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
import de.jpx3.intave.share.EntityRelativeMoveStep;
import de.jpx3.intave.share.RawVector3d;

import java.util.List;

import static de.jpx3.intave.packet.ConnectionState.PLAY;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;

public interface EntityRelativeMovePacket extends PacketContract, SingleEntityAddressed {
	List<EntityRelativeMoveStep> steps();

	default int stepCount() {
		return steps().size();
	}

	default RawVector3d delta(int index) {
		return steps().get(index).delta();
	}

	default boolean hasSteps() {
		return stepCount() != 0;
	}

	@Override
	default boolean appliesTo(ConnectionState state, PacketType packetType) {
		return state == PLAY
			&& (packetType == REL_ENTITY_MOVE || packetType == REL_ENTITY_MOVE_LOOK || packetType == ENTITY_LOOK);
	}
}

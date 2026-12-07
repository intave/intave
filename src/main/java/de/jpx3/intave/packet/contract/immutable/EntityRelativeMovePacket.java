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
import de.jpx3.intave.share.EntityRelativeMoveStep;
import de.jpx3.intave.share.RawVector3d;

import java.util.List;

public interface EntityRelativeMovePacket extends Packet, SingleEntityAddressed {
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
}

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

import de.jpx3.intave.share.RawVector3d;

public interface EntityRelativeMovement extends SingleEntityAddressed {
	int stepCount();

	RawVector3d delta(int index);

	default boolean hasSteps() {
		return stepCount() != 0;
	}
}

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

package de.jpx3.intave.world;

import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.world.section.Section;

public interface World {
	Section sectionAt(int x, int y, int z);

	default void setSectionAt(int x, int y, int z, Section section) {
		throw new UnsupportedOperationException("World is read-only");
	}

	default BlockState stateAt(int x, int y, int z) {
		return sectionAt(x >> 4, y >> 4, z >> 4).stateAt(x & 15, y & 15, z & 15);
	}

	default BlockState stateAt(BlockPosition position) {
		return stateAt(position.getX(), position.getY(), position.getZ());
	}
}

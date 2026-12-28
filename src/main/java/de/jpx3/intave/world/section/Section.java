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

package de.jpx3.intave.world.section;

import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.share.ReferenceCounted;

public interface Section extends ReferenceCounted {
	BlockState stateAt(int x, int y, int z);

	default void setStateAt(int x, int y, int z, BlockState state) {
		throw new UnsupportedOperationException("Section is read-only");
	}

	long hash();

	boolean identicalTo(Section other);

	int byteSize();

	Section mutableView();

	Section mutableCopy();

	boolean isMutable();

	static long key(int x, int y, int z) {
		return ((long) x & 0xFFFFL) << 32 | ((long) y & 0xFFFFL) << 16 | ((long) z & 0xFFFFL);
	}
}

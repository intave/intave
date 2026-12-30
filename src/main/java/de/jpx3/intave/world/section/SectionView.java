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

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.state.BlockState;

/** Read-only access using section-local coordinates. */
@FunctionalInterface
public interface SectionView {
	SectionView AIR = (x, y, z) -> Blocks.AIR.defaultBlockState();

	BlockState stateAt(int x, int y, int z);
}

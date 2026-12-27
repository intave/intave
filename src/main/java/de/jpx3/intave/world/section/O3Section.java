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

/**
 * Stores the smallest of runs, bit-packed palette indices and direct global IDs.
 * Each change re-encodes the section. Use {@link #from(Section)} after bulk edits.
 */
public final class O3Section extends CompressedSection {
	public O3Section() {
		this(Blocks.AIR.defaultBlockState());
	}

	public O3Section(BlockState initialState) {
		super(initialState, false);
	}

	private O3Section(O3Section source) {
		super(source);
	}

	private O3Section(Section source) {
		super(source, false);
	}

	public static O3Section from(Section source) {
		return new O3Section(source);
	}

	@Override
	public O3Section mutableView() {
		return isMutable() ? this : mutableCopy();
	}

	@Override
	public synchronized O3Section mutableCopy() {
		return new O3Section(this);
	}
}

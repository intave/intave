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
 * Applies Zstandard to the O3 representation when it reduces the stored size.
 * Each change re-encodes the section. Use {@link #from(Section)} after bulk edits.
 */
public final class O4Section extends CompressedSection {
	public O4Section() {
		this(Blocks.AIR.defaultBlockState());
	}

	public O4Section(BlockState initialState) {
		super(initialState, true);
	}

	private O4Section(O4Section source) {
		super(source);
	}

	private O4Section(Section source) {
		super(source, true);
	}

	public static O4Section from(Section source) {
		return new O4Section(source);
	}

	@Override
	public O4Section mutableView() {
		return isMutable() ? this : mutableCopy();
	}

	@Override
	public synchronized O4Section mutableCopy() {
		return new O4Section(this);
	}
}

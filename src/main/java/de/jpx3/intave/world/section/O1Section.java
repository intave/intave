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

import java.util.Arrays;

public final class O1Section extends AbstractSection {
	private static final BlockState[] EMPTY = new BlockState[VOLUME];

	static {
		Arrays.fill(EMPTY, Blocks.AIR.defaultBlockState());
	}

	private final BlockState[] states;

	public O1Section() {
		states = EMPTY.clone();
	}

	public O1Section(BlockState initialState) {
		states = new BlockState[EMPTY.length];
		Arrays.fill(states, requireRegistered(initialState));
	}

	private O1Section(O1Section source) {
		super(source);
		states = source.states.clone();
	}

	@Override
	BlockState state(int index) {
		return states[index];
	}

	@Override
	boolean replace(int index, BlockState state) {
		if (states[index] == state) {
			return false;
		}
		states[index] = state;
		return true;
	}

	@Override
	boolean sameStates(AbstractSection other) {
		if (other instanceof O1Section) {
			return Arrays.equals(states, ((O1Section) other).states);
		}
		return super.sameStates(other);
	}

	@Override
	public int byteSize() {
		return states.length * REFERENCE_BYTES;
	}

	@Override
	public O1Section mutableView() {
		return isMutable() ? this : mutableCopy();
	}

	@Override
	public synchronized O1Section mutableCopy() {
		return new O1Section(this);
	}
}

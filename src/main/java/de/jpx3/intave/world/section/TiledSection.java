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

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.state.BlockState;

import java.util.Arrays;

import static de.jpx3.intave.world.section.TiledStorage.MAX_STATES;

/**
 * Stores a palette and independently readable 4 x 2 x 4 tiles. Prefer {@link #from(Section)}
 * for bulk loading so the most common state can be omitted from the tile directory.
 */
public final class TiledSection extends AbstractSection {
	private BlockState uniformState;
	private TiledStorage tiles;
	private O2Section dense;

	public TiledSection() {
		this(Blocks.AIR.defaultBlockState());
	}

	public TiledSection(BlockState initialState) {
		uniformState = requireRegistered(initialState);
	}

	private TiledSection(TiledSection source) {
		super(source);
		uniformState = source.uniformState;
		if (source.tiles != null) {
			tiles = new TiledStorage(source.tiles);
		}
		if (source.dense != null) {
			dense = source.dense.mutableCopy();
		}
	}

	public static TiledSection from(Section source) {
		TiledSection result = tryConvert(source);
		if (result == null) {
			result = new TiledSection();
			result.useDenseStorage(source);
		}
		return result;
	}

	/**
	 * Returns null if the palette exceeds 128 states or the mixed section would
	 * take at least as much space as O2. Uniform sections always fit.
	 */
	public static @Nullable TiledSection tryConvert(Section source) {
		BlockState first = source.stateAt(0, 0, 0);
		TiledSection result = new TiledSection(first);
		byte[] slots = new byte[VOLUME];
		BlockState[] states = new BlockState[MAX_STATES];
		short[] counts = new short[MAX_STATES];
		states[0] = first;
		counts[0] = 1;
		int size = 1;
		for (int index = 1; index < VOLUME; index++) {
			BlockState state = source.stateAt(index & 15, index >>> 8, index >>> 4 & 15);
			int slot = 0;
			while (slot < size && states[slot] != state) {
				slot++;
			}
			if (slot == size) {
				if (size == MAX_STATES) {
					return null;
				}
				states[size++] = requireRegistered(state);
			}
			counts[slot]++;
			slots[TiledStorage.position(index)] = (byte) slot;
		}
		if (size == 1) {
			return result;
		}
		preferFrequentStates(slots, states, counts, size);
		result.tiles = new TiledStorage(Arrays.copyOf(states, size), slots);
		result.uniformState = null;
		return result.tiles.smallerThanO2() ? result : null;
	}

	// Tiles filled with slot zero are implicit. Slots below 16 fit the smaller formats.
	private static void preferFrequentStates(byte[] slots, BlockState[] states, short[] counts, int size) {
		byte[] order = new byte[size];
		for (int i = 0; i < size; i++) {
			order[i] = (byte) i;
		}
		int limit = size > 16 ? 16 : 1;
		for (int i = 0; i < limit; i++) {
			int best = i;
			for (int j = i + 1; j < size; j++) {
				if (counts[order[j]] > counts[order[best]]) {
					best = j;
				}
			}
			byte swap = order[i];
			order[i] = order[best];
			order[best] = swap;
			BlockState state = states[i];
			states[i] = states[best];
			states[best] = state;
		}
		byte[] remap = new byte[size];
		for (int i = 0; i < size; i++) {
			remap[order[i]] = (byte) i;
		}
		for (int i = 0; i < slots.length; i++) {
			slots[i] = remap[slots[i]];
		}
	}

	private void useDenseStorage(Section source) {
		O2Section result = new O2Section(source.stateAt(0, 0, 0));
		for (int index = 1; index < VOLUME; index++) {
			result.replace(index, requireRegistered(source.stateAt(index & 15, index >>> 8, index >>> 4 & 15)));
		}
		uniformState = null;
		tiles = null;
		dense = result;
	}

	@Override
	BlockState state(int index) {
		if (tiles != null) {
			return tiles.state(index);
		}
		return dense == null ? uniformState : dense.state(index);
	}

	@Override
	boolean replace(int index, BlockState state) {
		if (dense != null) {
			boolean changed = dense.replace(index, state);
			if (changed && dense.byteSize() == REFERENCE_BYTES) {
				uniformState = state;
				dense = null;
			}
			return changed;
		}
		if (tiles == null) {
			if (uniformState == state) {
				return false;
			}
			tiles = new TiledStorage(uniformState);
			uniformState = null;
		} else if (tiles.state(index) == state) {
			return false;
		}
		if (!tiles.replace(index, state)) {
			useDenseStorage(this);
			return dense.replace(index, state);
		}
		if (tiles.isUniform()) {
			uniformState = state;
			tiles = null;
		} else if (!tiles.smallerThanO2()) {
			useDenseStorage(this);
		}
		return true;
	}

	@Override
	public int byteSize() {
		if (tiles != null) {
			return tiles.byteSize();
		}
		return dense == null ? REFERENCE_BYTES : dense.byteSize();
	}

	@Override
	public TiledSection mutableView() {
		return isMutable() ? this : mutableCopy();
	}

	@Override
	public synchronized TiledSection mutableCopy() {
		return new TiledSection(this);
	}
}

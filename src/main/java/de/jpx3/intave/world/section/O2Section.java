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
import de.jpx3.intave.share.opt.PackedIntCube;

import java.util.Arrays;

public final class O2Section extends AbstractSection {
	private static final int MAX_PALETTE_SIZE = 256;

	private BlockState uniformState;
	private BlockState[] palette;
	private short[] uses;
	private PackedIntCube entries;
	// In global-ID mode, no adjacent differences means the whole section is uniform again.
	private int adjacentDifferences;

	public O2Section() {
		this(Blocks.AIR.defaultBlockState());
	}

	public O2Section(BlockState initialState) {
		uniformState = requireRegistered(initialState);
	}

	private O2Section(O2Section source) {
		super(source);
		uniformState = source.uniformState;
		adjacentDifferences = source.adjacentDifferences;
		if (source.palette != null) {
			palette = source.palette.clone();
			uses = source.uses.clone();
		}
		if (source.entries != null) {
			entries = source.entries.mutableCopy();
		}
	}

	@Override
	BlockState state(int index) {
		if (uniformState != null) {
			return uniformState;
		}
		int entry = entries.get(index);
		return palette == null ? Blocks.stateByGlobalId(entry) : palette[entry];
	}

	@Override
	boolean replace(int index, BlockState state) {
		if (uniformState != null) {
			if (state == uniformState) {
				return false;
			}
			palette = new BlockState[]{uniformState, state};
			uses = new short[]{VOLUME - 1, 1};
			entries = new PackedIntCube(SIDE);
			entries.set(index, 1);
			uniformState = null;
			return true;
		}

		int previous = entries.get(index);
		if (palette == null) {
			return replaceGlobalId(index, previous, state);
		}
		if (palette[previous] == state) {
			return false;
		}
		if (--uses[previous] == 0) {
			palette[previous] = null;
		}

		int slot = paletteSlot(state);
		if (slot == -1) {
			switchToGlobalIds(index, state.globalId());
		} else if (++uses[slot] == VOLUME) {
			makeUniform(state);
		} else {
			entries.set(index, slot);
		}
		return true;
	}

	private int paletteSlot(BlockState state) {
		int free = -1;
		for (int slot = 0; slot < palette.length; slot++) {
			if (palette[slot] == state) {
				return slot;
			}
			if (free == -1 && palette[slot] == null) {
				free = slot;
			}
		}
		if (free == -1) {
			if (palette.length == MAX_PALETTE_SIZE) {
				return -1;
			}
			free = palette.length;
			palette = Arrays.copyOf(palette, free * 2);
			uses = Arrays.copyOf(uses, free * 2);
		}
		palette[free] = state;
		return free;
	}

	private void switchToGlobalIds(int changedIndex, int newId) {
		int maxId = newId;
		for (BlockState state : palette) {
			maxId = Math.max(maxId, state.globalId());
		}
		PackedIntCube globalIds = new PackedIntCube(SIDE, Integer.SIZE - Integer.numberOfLeadingZeros(maxId));
		int previous = -1;
		for (int index = 0; index < VOLUME; index++) {
			int id = index == changedIndex ? newId : palette[entries.get(index)].globalId();
			if (index > 0 && id != previous) {
				adjacentDifferences++;
			}
			globalIds.set(index, id);
			previous = id;
		}
		entries = globalIds;
		palette = null;
		uses = null;
	}

	private boolean replaceGlobalId(int index, int previous, BlockState state) {
		int id = state.globalId();
		if (previous == id) {
			return false;
		}
		if (index > 0) {
			adjacentDifferences += differenceChange(entries.get(index - 1), previous, id);
		}
		if (index + 1 < VOLUME) {
			adjacentDifferences += differenceChange(entries.get(index + 1), previous, id);
		}
		if (adjacentDifferences == 0) {
			makeUniform(state);
		} else {
			entries.set(index, id);
		}
		return true;
	}

	private static int differenceChange(int neighbor, int previous, int id) {
		if (neighbor == previous) {
			return 1;
		}
		return neighbor == id ? -1 : 0;
	}

	private void makeUniform(BlockState state) {
		uniformState = state;
		palette = null;
		uses = null;
		entries = null;
	}

	@Override
	public int byteSize() {
		if (uniformState != null) {
			return REFERENCE_BYTES;
		}
		int paletteBytes = palette == null ? 0 : palette.length * (REFERENCE_BYTES + Short.BYTES);
		return entries.byteSize() + paletteBytes;
	}

	@Override
	public O2Section mutableView() {
		return isMutable() ? this : mutableCopy();
	}

	@Override
	public synchronized O2Section mutableCopy() {
		return new O2Section(this);
	}
}

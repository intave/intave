/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.world.section;

import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.world.PalettedContainer;
import de.jpx3.intave.world.PalettedContainerType;

import java.util.Arrays;

public final class PalettedSection extends AbstractSection {
	private final BlockRegistry registry;
	private final PalettedContainer palette;
	private int[][] layers;

	public PalettedSection(BlockRegistry registry, PalettedContainer palette) {
		if (palette.kind() != PalettedContainerType.BLOCK_STATES) {
			throw new IllegalArgumentException("Expected a block state palette");
		}
		this.registry = registry;
		this.palette = palette;
	}

	private PalettedSection(PalettedSection source) {
		super(source);
		registry = source.registry;
		palette = source.palette;
		if (source.layers != null) {
			layers = source.layers.clone();
			for (int y = 0; y < SIDE; y++) {
				if (layers[y] != null) {
					layers[y] = layers[y].clone();
				}
			}
		}
	}

	private int wireId(int index) {
		int[] layer = layers == null ? null : layers[index >> 8];
		return layer == null ? palette.value(index) : layer[index & 255];
	}

	public int wireIdAt(int x, int y, int z) {
		int id = wireId(index(x, y, z));
		return registry.hasStateId(id) ? id : -1;
	}

	@Override
	BlockState state(int index) {
		int id = wireId(index);
		return registry.hasStateId(id) ? registry.stateById(id) : Blocks.AIR.defaultBlockState();
	}

	public synchronized boolean setWireIdAt(int x, int y, int z, int id) {
		requireMutable();
		boolean changed = replaceId(index(x, y, z), id);
		if (changed) {
			invalidateHash();
		}
		return changed;
	}

	@Override
	boolean replace(int index, BlockState state) {
		return replaceId(index, registry.stateId(state));
	}

	private boolean replaceId(int index, int id) {
		if (wireId(index) == id) {
			return false;
		}
		if (layers == null) {
			layers = new int[SIDE][];
		}
		int y = index >> 8;
		int[] layer = layers[y];
		if (layer == null) {
			layer = new int[SIDE * SIDE];
			if (palette.bitsPerEntry() == 0) {
				int initial = palette.value(0);
				if (initial != 0) {
					Arrays.fill(layer, initial);
				}
			} else {
				for (int i = 0; i < layer.length; i++) {
					layer[i] = palette.value((y << 8) | i);
				}
			}
			layers[y] = layer;
		}
		layer[index & 255] = id;
		return true;
	}

	public PalettedContainer baseContainer() {
		return palette;
	}

	@Override
	public boolean hasPrivateLayer(int localY) {
		return layers != null && layers[localY] != null;
	}

	public int layerBytes() {
		int size = 0;
		if (layers != null) {
			size += layers.length * REFERENCE_BYTES;
			for (int[] layer : layers) {
				if (layer != null) {
					size += layer.length * Integer.BYTES;
				}
			}
		}
		return size;
	}

	@Override
	public int byteSize() {
		return palette.byteSize() + layerBytes();
	}

	@Override
	public PalettedSection mutableView() {
		return isMutable() ? this : mutableCopy();
	}

	@Override
	public synchronized PalettedSection mutableCopy() {
		return new PalettedSection(this);
	}
}

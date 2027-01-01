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

package de.jpx3.intave.world;

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.world.section.PalettedSection;
import de.jpx3.intave.world.section.SectionView;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;

final class SectionPredictions implements SectionView {
	private static final int INITIAL_CAPACITY = 4;
	private final Int2ObjectOpenHashMap<Prediction> blocks = new Int2ObjectOpenHashMap<>(INITIAL_CAPACITY);
	private ClientChunkColumn column;
	private int sectionIndex;

	void attachTo(ClientChunkColumn column, int sectionIndex) {
		this.column = column;
		this.sectionIndex = sectionIndex;
		column.setSectionPredictions(sectionIndex, this);
	}

	void detach() {
		column.setSectionPredictions(sectionIndex, null);
		column = null;
	}

	@Override
	public BlockState stateAt(int x, int y, int z) {
		Prediction prediction = blocks.get(localBlockIndex(x, y, z));
		if (prediction != null) {
			return prediction.state();
		}
		PalettedSection section = column.sections[sectionIndex];
		return section == null ? Blocks.AIR.defaultBlockState() : section.stateAt(x, y, z);
	}

	void predictBlockState(int x, int y, int z, BlockState state, int sequence) {
		int index = localBlockIndex(x, y, z);
		Prediction previous = blocks.get(index);
		if (previous == null) {
			blocks.put(index, new Prediction(state, sequence));
		} else {
			previous.update(state, sequence);
		}
	}

	boolean hasPredictionAt(int x, int y, int z, boolean sequencedOnly) {
		Prediction prediction = blocks.get(localBlockIndex(x, y, z));
		return prediction != null && (!sequencedOnly || prediction.isSequenced());
	}

	boolean discardPredictionAt(int x, int y, int z) {
		return blocks.remove(localBlockIndex(x, y, z)) != null;
	}

	boolean discardUnsequencedPredictionAt(BlockPosition position) {
		int index = localBlockIndex(position.getX(), position.getY(), position.getZ());
		Prediction prediction = blocks.get(index);
		if (prediction == null || prediction.isSequenced()) {
			return false;
		}
		blocks.remove(index);
		return true;
	}

	boolean acknowledgeThrough(int sequence) {
		return blocks.values().removeIf(prediction -> prediction.isAcknowledgedBy(sequence));
	}

	int size() {
		return blocks.size();
	}

	boolean isEmpty() {
		return blocks.isEmpty();
	}

	boolean trimForReuse() {
		return blocks.trim(INITIAL_CAPACITY);
	}

	private static int localBlockIndex(int x, int y, int z) {
		return (y & 15) << 8 | (z & 15) << 4 | (x & 15);
	}
}

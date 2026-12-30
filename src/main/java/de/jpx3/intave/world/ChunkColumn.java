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

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.share.PalettedContainer;
import de.jpx3.intave.share.PalettedContainerType;
import de.jpx3.intave.world.section.PalettedSection;
import de.jpx3.intave.world.section.SectionView;

final class ChunkColumn {
	private static final PalettedContainer AIR = PalettedContainer.single(PalettedContainerType.BLOCK_STATES, 0);
	final int x, z;
	final PalettedSection[] sections;
	private final BlockRegistry registry;
	private SectionPredictions[] predictions;
	boolean loaded;
	int pending;

	ChunkColumn(int x, int z, int count, BlockRegistry registry) {
		this.x = x;
		this.z = z;
		this.sections = new PalettedSection[count];
		this.registry = registry;
	}

	boolean canReadSection(int index) {
		return loaded && index >= 0 && index < sections.length;
	}

	SectionView sectionViewAt(int index) {
		SectionPredictions predicted = sectionPredictionsAt(index);
		if (predicted != null) {
			return predicted;
		}
		PalettedSection section = sections[index];
		return section == null ? SectionView.AIR : section;
	}

	@Nullable SectionPredictions sectionPredictionsAt(int index) {
		return predictions == null ? null : predictions[index];
	}

	void setSectionPredictions(int index, @Nullable SectionPredictions section) {
		if (predictions == null) {
			predictions = new SectionPredictions[sections.length];
		}
		predictions[index] = section;
	}

	boolean hasPredictionStorage() {
		return predictions != null;
	}

	PalettedSection getOrCreateWritableSection(int index) {
		PalettedSection section = sections[index];
		section = section == null ? new PalettedSection(registry, AIR) : section.mutableView();
		sections[index] = section;
		return section;
	}
}

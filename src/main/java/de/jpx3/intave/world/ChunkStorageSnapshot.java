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

import de.jpx3.intave.share.PalettedContainer;
import de.jpx3.intave.world.section.PalettedSection;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/** Only immutable containers may leave the player's event loop. Keep one reference per stored section. */
public final class ChunkStorageSnapshot {
	public final int columnCount;
	public final List<PalettedContainer> containers;
	public final long layerBytes;

	ChunkStorageSnapshot(Collection<ChunkColumn> columns) {
		columnCount = columns.size();
		List<PalettedContainer> bases = new ArrayList<>();
		long bytes = 0;
		for (ChunkColumn column : columns) {
			for (PalettedSection section : column.sections) {
				if (section != null) {
					bases.add(section.baseContainer());
					bytes += section.layerBytes();
				}
			}
		}
		containers = Collections.unmodifiableList(bases);
		layerBytes = bytes;
	}
}

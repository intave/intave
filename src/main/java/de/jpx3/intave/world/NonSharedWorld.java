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

import de.jpx3.intave.world.section.Section;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

public final class NonSharedWorld implements World {
	private final Long2ObjectMap<Section> sections = new Long2ObjectOpenHashMap<>();

	@Override
	public Section sectionAt(int x, int y, int z) {
		return sections.get(Section.key(x, y, z));
	}

	@Override
	public void setSectionAt(int x, int y, int z, Section section) {
		sections.put(Section.key(x, y, z), section);
	}
}

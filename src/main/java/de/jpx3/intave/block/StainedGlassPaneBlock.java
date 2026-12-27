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

package de.jpx3.intave.block;

import de.jpx3.intave.block.type.Material;

public final class StainedGlassPaneBlock extends IronBarsBlock {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(0.3F)
		.doesNotSuffocate()
		.build();

	static boolean appliesTo(Material material) {
		return material.name().endsWith("_STAINED_GLASS_PANE");
	}

	StainedGlassPaneBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}
}

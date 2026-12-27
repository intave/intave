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

public class HalfTransparentBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(2.8F)
		.friction(0.989F)
		.build();

	static boolean appliesTo(Material material) {
		return material == Material.BLUE_ICE;
	}

	HalfTransparentBlock(Material material, StateDefinition definition) {
		this(material, PROPERTIES, definition);
	}

	HalfTransparentBlock(Material material, BlockProperties properties, StateDefinition definition) {
		super(material, properties, definition);
	}
}

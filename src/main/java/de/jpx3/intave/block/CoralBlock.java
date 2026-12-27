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

public final class CoralBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(1.5F)
		.requiresCorrectTool()
		.build();

	static boolean appliesTo(Material material) {
		String name = material.name();
		return name.endsWith("_CORAL_BLOCK") && !name.startsWith("DEAD_");
	}

	CoralBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}
}

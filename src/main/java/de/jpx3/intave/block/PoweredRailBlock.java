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

public final class PoweredRailBlock extends BaseRailBlock {
	private static final BlockProperties PROPERTIES = BlockProperties.builder().hardness(0.7F).noCollision().build();

	static boolean appliesTo(Material material) {
		return material == Material.POWERED_RAIL || material == Material.ACTIVATOR_RAIL;
	}

	PoweredRailBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}
}

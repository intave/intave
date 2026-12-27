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

import java.util.EnumSet;

public final class WeatheringCopperFullBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(3.0F)
		.requiresCorrectTool()
		.build();
	private static final EnumSet<Material> MATERIALS = EnumSet.of(
		Material.COPPER_BLOCK, Material.EXPOSED_COPPER, Material.WEATHERED_COPPER, Material.OXIDIZED_COPPER,
		Material.CUT_COPPER, Material.EXPOSED_CUT_COPPER, Material.WEATHERED_CUT_COPPER,
		Material.OXIDIZED_CUT_COPPER, Material.CHISELED_COPPER, Material.EXPOSED_CHISELED_COPPER,
		Material.WEATHERED_CHISELED_COPPER, Material.OXIDIZED_CHISELED_COPPER
	);

	static boolean appliesTo(Material material) {
		return MATERIALS.contains(material);
	}

	WeatheringCopperFullBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}
}

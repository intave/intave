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

public final class DropExperienceBlock extends Block {
	static boolean appliesTo(Material material) {
		return material.name().endsWith("_ORE") && !RedStoneOreBlock.appliesTo(material);
	}

	private static BlockProperties propertiesFor(Material material) {
		switch (material) {
			case DEEPSLATE_GOLD_ORE:
			case DEEPSLATE_IRON_ORE:
			case DEEPSLATE_COAL_ORE:
			case DEEPSLATE_LAPIS_ORE:
			case DEEPSLATE_DIAMOND_ORE:
			case DEEPSLATE_EMERALD_ORE:
			case DEEPSLATE_COPPER_ORE:
				return BlockProperties.builder().hardness(4.5F).requiresCorrectTool().build();
			default:
				return BlockProperties.builder().hardness(3.0F).requiresCorrectTool().build();
		}
	}

	DropExperienceBlock(Material material, StateDefinition definition) {
		super(material, propertiesFor(material), definition);
	}
}

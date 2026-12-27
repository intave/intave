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

import static de.jpx3.intave.block.state.property.BlockStateProperties.LIT;

public final class RedStoneOreBlock extends Block {
	static boolean appliesTo(Material material) {
		return material == Material.REDSTONE_ORE || material == Material.DEEPSLATE_REDSTONE_ORE;
	}

	private static BlockProperties propertiesFor(Material material) {
		if (material == Material.DEEPSLATE_REDSTONE_ORE) {
			return BlockProperties.builder().hardness(4.5F).requiresCorrectTool().build();
		}
		return BlockProperties.builder().hardness(3.0F).requiresCorrectTool().build();
	}

	RedStoneOreBlock(Material material, StateDefinition definition) {
		super(material, propertiesFor(material), definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(LIT, false);
	}
}

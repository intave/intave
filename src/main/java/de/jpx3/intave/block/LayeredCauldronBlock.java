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

import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;

import static de.jpx3.intave.block.state.property.BlockStateProperties.LEVEL_CAULDRON;
import static de.jpx3.intave.block.state.property.BlockStateProperties.LEVEL_CAULDRON_WITH_EMPTY;

public final class LayeredCauldronBlock extends AbstractCauldronBlock {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(2.0F)
		.requiresCorrectTool()
		.doesNotSuffocate()
		.build();

	static boolean appliesTo(Material material) {
		return material == Material.WATER_CAULDRON || material == Material.POWDER_SNOW_CAULDRON;
	}

	LayeredCauldronBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		if (builder.isLegacy()) {
			builder.add(LEVEL_CAULDRON_WITH_EMPTY, 1);
		} else {
			builder.add(LEVEL_CAULDRON, 1);
		}
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(LEVEL_CAULDRON_WITH_EMPTY, metadata);
	}
}

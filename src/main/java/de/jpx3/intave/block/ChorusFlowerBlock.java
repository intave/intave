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

import static de.jpx3.intave.block.state.property.BlockStateProperties.AGE_5;

public final class ChorusFlowerBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(0.4F)
		.doesNotSuffocate()
		.build();

	static boolean appliesTo(Material material) {
		return material == Material.CHORUS_FLOWER;
	}

	ChorusFlowerBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(AGE_5, 0);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(AGE_5, metadata);
	}
}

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

import static de.jpx3.intave.block.state.property.BlockStateProperties.*;

public final class HugeMushroomBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder().hardness(0.2F).build();

	static boolean appliesTo(Material material) {
		return material == Material.BROWN_MUSHROOM_BLOCK
			|| material == Material.RED_MUSHROOM_BLOCK
			|| material == Material.MUSHROOM_STEM;
	}

	HugeMushroomBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(DOWN, true);
		builder.add(EAST, true);
		builder.add(NORTH, true);
		builder.add(SOUTH, true);
		builder.add(UP, true);
		builder.add(WEST, true);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		// Cap metadata 1 through 9 forms a north-west to south-east grid.
		boolean stem = metadata == 10;
		boolean allFaces = metadata >= 14;
		boolean cap = metadata >= 1 && metadata <= 9;
		return defaultBlockState()
			.withProperty(DOWN, allFaces)
			.withProperty(UP, allFaces || cap)
			.withProperty(NORTH, allFaces || stem || (cap && metadata <= 3))
			.withProperty(SOUTH, allFaces || stem || (cap && metadata >= 7))
			.withProperty(WEST, allFaces || stem || (cap && metadata % 3 == 1))
			.withProperty(EAST, allFaces || stem || (cap && metadata % 3 == 0));
	}
}

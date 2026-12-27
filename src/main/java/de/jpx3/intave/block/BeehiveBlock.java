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
import de.jpx3.intave.share.Direction;

import static de.jpx3.intave.block.state.property.BlockStateProperties.HORIZONTAL_FACING;
import static de.jpx3.intave.block.state.property.BlockStateProperties.LEVEL_HONEY;

public final class BeehiveBlock extends Block {
	static boolean appliesTo(Material material) {
		return material == Material.BEE_NEST || material == Material.BEEHIVE;
	}

	private static BlockProperties propertiesFor(Material material) {
		if (material == Material.BEEHIVE) {
			return BlockProperties.builder().hardness(0.6F).build();
		}
		return BlockProperties.builder().hardness(0.3F).build();
	}

	BeehiveBlock(Material material, StateDefinition definition) {
		super(material, propertiesFor(material), definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
		builder.add(LEVEL_HONEY, 0);
	}
}

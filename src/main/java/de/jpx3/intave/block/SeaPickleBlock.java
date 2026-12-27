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

import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.state.property.BlockStateProperties.PICKLES;
import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;
import static de.jpx3.intave.block.shape.BlockShapes.column;

public final class SeaPickleBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder().doesNotSuffocate().build();
	private static final BlockShape[] SHAPES = {
		column(4, 0, 6), column(10, 0, 6), column(12, 0, 6), column(12, 0, 7)
	};

	static boolean appliesTo(Material material) {
		return material == Material.SEA_PICKLE;
	}

	SeaPickleBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(PICKLES, 1);
		builder.add(WATERLOGGED, true);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return SHAPES[state.property(PICKLES) - 1];
	}
}

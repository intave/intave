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

import static de.jpx3.intave.block.state.property.BlockStateProperties.CANDLES;
import static de.jpx3.intave.block.state.property.BlockStateProperties.LIT;
import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;
import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.block.shape.BlockShapes.column;

public final class CandleBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(0.1F)
		.doesNotSuffocate()
		.build();
	private static final BlockShape[] SHAPES = {
		column(2, 0, 6), box(5, 0, 6, 11, 6, 9), box(5, 0, 6, 10, 6, 11), box(5, 0, 5, 11, 6, 10)
	};

	static boolean appliesTo(Material material) {
		return material == Material.CANDLE || material.name().endsWith("_CANDLE");
	}

	CandleBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(CANDLES, 1);
		builder.add(LIT, false);
		builder.add(WATERLOGGED, false);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return SHAPES[state.property(CANDLES) - 1];
	}
}

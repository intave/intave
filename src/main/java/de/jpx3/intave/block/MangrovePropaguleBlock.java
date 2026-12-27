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
import de.jpx3.intave.block.shape.ShiftedBlockShape;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.state.property.BlockStateProperties.AGE_4;
import static de.jpx3.intave.block.state.property.BlockStateProperties.HANGING;
import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;
import static de.jpx3.intave.block.shape.BlockShapes.column;

public final class MangrovePropaguleBlock extends SaplingBlock {
	private final BlockShape[] growth;

	static boolean appliesTo(Material material) {
		return material == Material.MANGROVE_PROPAGULE;
	}

	MangrovePropaguleBlock(Material material, StateDefinition definition) {
		super(material, BlockProperties.OFFSET_PLANT, definition);
		int[] bottoms = {13, 10, 7, 3, 0};
		growth = new BlockShape[bottoms.length];
		for (int age = 0; age < bottoms.length; age++) {
			growth[age] = new ShiftedBlockShape(column(2, bottoms[age], 16), BlockProperties.OFFSET_PLANT);
		}
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		super.createBlockStateDefinition(builder);
		builder.add(AGE_4, 0);
		builder.add(HANGING, false);
		builder.add(WATERLOGGED, false);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		int age = state.property(HANGING) ? state.property(AGE_4) : 4;
		return growth[age];
	}
}

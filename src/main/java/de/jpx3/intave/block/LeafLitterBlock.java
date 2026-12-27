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
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import java.util.Map;

import static de.jpx3.intave.block.state.property.BlockStateProperties.HORIZONTAL_FACING;
import static de.jpx3.intave.block.state.property.BlockStateProperties.SEGMENT_AMOUNT;
import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.block.shape.BlockShapes.height;
import static de.jpx3.intave.block.shape.BlockShapes.rotateHorizontal;

public final class LeafLitterBlock extends Block {
	private static final Map<Direction, BlockShape> ONE = rotateHorizontal(box(0, 0, 0, 8, 1, 8));
	private static final Map<Direction, BlockShape> TWO = rotateHorizontal(box(0, 0, 0, 8, 1, 16));
	private static final BlockShape FULL = height(1);

	static boolean appliesTo(Material material) {
		return material == Material.LEAF_LITTER;
	}

	LeafLitterBlock(Material material, StateDefinition definition) {
		super(material, BlockProperties.NO_COLLISION, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
		builder.add(SEGMENT_AMOUNT, 1);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		Direction facing = state.property(HORIZONTAL_FACING);
		switch (state.property(SEGMENT_AMOUNT)) {
			case 1: return ONE.get(facing);
			case 2: return TWO.get(facing);
			default: return FULL;
		}
	}
}

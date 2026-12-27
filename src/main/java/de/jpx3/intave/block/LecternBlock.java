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

import static de.jpx3.intave.block.state.property.BlockStateProperties.HAS_BOOK;
import static de.jpx3.intave.block.state.property.BlockStateProperties.HORIZONTAL_FACING;
import static de.jpx3.intave.block.state.property.BlockStateProperties.POWERED;
import static de.jpx3.intave.block.shape.BlockShapes.*;

public final class LecternBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(2.5F)
		.doesNotSuffocate()
		.build();
	private static final BlockShape STAND = merge(height(2), column(8, 2, 14));
	private static final Map<Direction, BlockShape> SHAPES = rotateHorizontal(optimize(merge(
		STAND,
		box(0, 10, 1, 16, 14, 5.333333),
		box(0, 12, 5.333333, 16, 16, 9.666667),
		box(0, 14, 9.666667, 16, 18, 14)
	)));

	static boolean appliesTo(Material material) {
		return material == Material.LECTERN;
	}

	LecternBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
		builder.add(HAS_BOOK, false);
		builder.add(POWERED, false);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return SHAPES.get(state.property(HORIZONTAL_FACING));
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		return STAND;
	}
}

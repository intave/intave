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
import de.jpx3.intave.share.WallSide;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.shape.BlockShapes.*;
import static de.jpx3.intave.block.state.property.BlockStateProperties.*;

public final class MossyCarpetBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(0.1F)
		.doesNotSuffocate()
		.build();
	private static final BlockShape CARPET = height(1);
	private static final BlockShape LOW = box(0, 0, 0, 16, 10, 1);
	private static final BlockShape TALL = box(0, 0, 0, 16, 16, 1);
	private static final HorizontalShapes BOTTOM_SHAPES = new HorizontalShapes(CARPET, LOW, TALL);
	private static final HorizontalShapes WALL_SHAPES = new HorizontalShapes(emptyShape(), LOW, TALL);

	static boolean appliesTo(Material material) {
		return material == Material.PALE_MOSS_CARPET;
	}

	MossyCarpetBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(BOTTOM, true);
		builder.add(EAST_WALL, WallSide.NONE);
		builder.add(NORTH_WALL, WallSide.NONE);
		builder.add(SOUTH_WALL, WallSide.NONE);
		builder.add(WEST_WALL, WallSide.NONE);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		HorizontalShapes shapes = state.property(BOTTOM) ? BOTTOM_SHAPES : WALL_SHAPES;
		BlockShape shape = shapes.get(
			state.property(NORTH_WALL), state.property(EAST_WALL), state.property(SOUTH_WALL), state.property(WEST_WALL)
		);
		return shape.isEmpty() ? originCube() : shape;
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		return state.property(BOTTOM) ? CARPET : emptyShape();
	}
}

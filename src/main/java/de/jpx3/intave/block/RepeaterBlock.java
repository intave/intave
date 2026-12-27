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

import static de.jpx3.intave.block.shape.BlockShapes.height;
import static de.jpx3.intave.block.state.property.BlockStateProperties.*;

public final class RepeaterBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder().doesNotSuffocate().build();
	private static final BlockShape SHAPE = height(2);

	static boolean appliesTo(Material material) {
		return material == Material.REPEATER;
	}

	RepeaterBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(DELAY, 1);
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
		builder.add(LOCKED, false);
		builder.add(POWERED, false);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState()
			.withProperty(HORIZONTAL_FACING, Direction.getHorizontal(metadata & 3))
			.withProperty(DELAY, 1 + (metadata >> 2));
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return SHAPE;
	}
}

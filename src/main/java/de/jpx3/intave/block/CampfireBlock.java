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

public final class CampfireBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(2.0F)
		.doesNotSuffocate()
		.build();
	private static final BlockShape SHAPE = height(7);

	static boolean appliesTo(Material material) {
		return material == Material.CAMPFIRE || material == Material.SOUL_CAMPFIRE;
	}

	CampfireBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
		builder.add(LIT, true);
		builder.add(SIGNAL_FIRE, false);
		builder.add(WATERLOGGED, false);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return SHAPE;
	}
}

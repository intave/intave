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

import static de.jpx3.intave.block.state.property.BlockStateProperties.FACING;
import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;
import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.block.shape.BlockShapes.rotateAll;

public final class AmethystClusterBlock extends AmethystBlock {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(1.5F)
		.doesNotSuffocate()
		.build();
	private static final Map<Direction, BlockShape> SMALL = rotateAll(column(8, 0, 3));
	private static final Map<Direction, BlockShape> MEDIUM = rotateAll(column(10, 0, 4));
	private static final Map<Direction, BlockShape> LARGE = rotateAll(column(10, 0, 5));
	private static final Map<Direction, BlockShape> CLUSTER = rotateAll(column(10, 0, 7));

	static boolean appliesTo(Material material) {
		return material == Material.AMETHYST_CLUSTER
			|| material == Material.LARGE_AMETHYST_BUD
			|| material == Material.MEDIUM_AMETHYST_BUD
			|| material == Material.SMALL_AMETHYST_BUD;
	}

	AmethystClusterBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(FACING, Direction.UP);
		builder.add(WATERLOGGED, false);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		Direction facing = state.property(FACING);
		switch (material()) {
			case SMALL_AMETHYST_BUD: return SMALL.get(facing);
			case MEDIUM_AMETHYST_BUD: return MEDIUM.get(facing);
			case LARGE_AMETHYST_BUD: return LARGE.get(facing);
			default: return CLUSTER.get(facing);
		}
	}
}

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
import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.block.shape.BlockShapes.rotateHorizontal;

public class WallSkullBlock extends AbstractSkullBlock {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(1.0F)
		.doesNotSuffocate()
		.build();
	private static final Map<Direction, BlockShape> SHAPES = rotateHorizontal(box(4, 4, 8, 12, 12, 16));

	static boolean appliesTo(Material material) {
		return material == Material.SKELETON_WALL_SKULL
			|| material == Material.ZOMBIE_WALL_HEAD
			|| material == Material.CREEPER_WALL_HEAD
			|| material == Material.DRAGON_WALL_HEAD;
	}

	WallSkullBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		super.createBlockStateDefinition(builder);
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return SHAPES.get(state.property(HORIZONTAL_FACING));
	}
}

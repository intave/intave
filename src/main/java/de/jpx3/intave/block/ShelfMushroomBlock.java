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

import static de.jpx3.intave.block.state.property.BlockStateProperties.AGE_1;
import static de.jpx3.intave.block.state.property.BlockStateProperties.HORIZONTAL_FACING;
import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.block.shape.BlockShapes.merge;
import static de.jpx3.intave.block.shape.BlockShapes.rotateHorizontal;

public final class ShelfMushroomBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.bounceRestitution(0.75F)
		.doesNotSuffocate()
		.build();
	private static final Map<Direction, BlockShape> SMALL = rotateHorizontal(merge(
		box(5, 8, 12, 11, 9, 16), box(3, 9, 9, 13, 11, 16)
	));
	private static final Map<Direction, BlockShape> LARGE = rotateHorizontal(merge(
		box(4, 6, 10, 12, 8, 16), box(1, 8, 6, 15, 11, 16)
	));

	static boolean appliesTo(Material material) {
		return material == Material.SHELF_MUSHROOM;
	}

	ShelfMushroomBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(AGE_1, 0);
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		return (state.property(AGE_1) == 0 ? SMALL : LARGE).get(state.property(HORIZONTAL_FACING));
	}
}

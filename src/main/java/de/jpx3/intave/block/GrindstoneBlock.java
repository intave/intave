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
import de.jpx3.intave.share.AttachFace;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import java.util.Map;

import static de.jpx3.intave.block.state.property.BlockStateProperties.ATTACH_FACE;
import static de.jpx3.intave.block.state.property.BlockStateProperties.HORIZONTAL_FACING;
import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.block.shape.BlockShapes.merge;
import static de.jpx3.intave.block.shape.BlockShapes.rotateHorizontal;

public final class GrindstoneBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(2.0F)
		.requiresCorrectTool()
		.doesNotSuffocate()
		.build();
	private static final Map<Direction, BlockShape> FLOOR = rotateHorizontal(merge(
		box(4, 4, 2, 12, 16, 14),
		box(2, 0, 6, 4, 7, 10), box(12, 0, 6, 14, 7, 10),
		box(2, 7, 5, 4, 13, 11), box(12, 7, 5, 14, 13, 11)
	));
	private static final Map<Direction, BlockShape> CEILING = rotateHorizontal(merge(
		box(4, 0, 2, 12, 12, 14),
		box(2, 9, 6, 4, 16, 10), box(12, 9, 6, 14, 16, 10),
		box(2, 3, 5, 4, 9, 11), box(12, 3, 5, 14, 9, 11)
	));
	private static final Map<Direction, BlockShape> WALL = rotateHorizontal(merge(
		box(4, 2, 0, 12, 14, 12),
		box(2, 6, 9, 4, 10, 16), box(12, 6, 9, 14, 10, 16),
		box(2, 5, 3, 4, 11, 9), box(12, 5, 3, 14, 11, 9)
	));

	static boolean appliesTo(Material material) {
		return material == Material.GRINDSTONE;
	}

	GrindstoneBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(ATTACH_FACE, AttachFace.WALL);
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		Direction facing = state.property(HORIZONTAL_FACING);
		switch (state.property(ATTACH_FACE)) {
			case FLOOR: return FLOOR.get(facing);
			case CEILING: return CEILING.get(facing);
			default: return WALL.get(facing);
		}
	}
}

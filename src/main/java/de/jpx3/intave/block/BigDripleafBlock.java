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
import de.jpx3.intave.share.Tilt;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import java.util.Map;

import static de.jpx3.intave.block.state.property.BlockStateProperties.HORIZONTAL_FACING;
import static de.jpx3.intave.block.state.property.BlockStateProperties.TILT;
import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;
import static de.jpx3.intave.block.shape.BlockShapes.*;

public final class BigDripleafBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(0.1F)
		.doesNotSuffocate()
		.build();
	private static final BlockShape FLAT = box(0, 11, 0, 16, 15, 16);
	private static final BlockShape TILTED = box(0, 11, 0, 16, 13, 16);
	private static final Map<Direction, BlockShape> UPRIGHT = rotateHorizontal(merge(box(5, 0, 9, 11, 11, 15), FLAT));
	private static final Map<Direction, BlockShape> PARTIAL = rotateHorizontal(merge(box(5, 0, 9, 11, 11, 15), TILTED));
	private static final Map<Direction, BlockShape> STEM = rotateHorizontal(box(5, 0, 9, 11, 13, 15));

	static boolean appliesTo(Material material) {
		return material == Material.BIG_DRIPLEAF;
	}

	BigDripleafBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
		builder.add(TILT, Tilt.NONE);
		builder.add(WATERLOGGED, false);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		Direction facing = state.property(HORIZONTAL_FACING);
		switch (state.property(TILT)) {
			case FULL: return STEM.get(facing);
			case PARTIAL: return PARTIAL.get(facing);
			default: return UPRIGHT.get(facing);
		}
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		switch (state.property(TILT)) {
			case FULL: return emptyShape();
			case PARTIAL: return TILTED;
			default: return FLAT;
		}
	}
}

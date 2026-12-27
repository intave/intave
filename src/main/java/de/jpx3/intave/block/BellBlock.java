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
import de.jpx3.intave.share.BellAttachment;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import java.util.Map;

import static de.jpx3.intave.block.state.property.BlockStateProperties.BELL_ATTACHMENT;
import static de.jpx3.intave.block.state.property.BlockStateProperties.HORIZONTAL_FACING;
import static de.jpx3.intave.block.state.property.BlockStateProperties.POWERED;
import static de.jpx3.intave.block.shape.BlockShapes.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_15;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_4;

public final class BellBlock extends Block {
	private static final BlockProperties LEGACY_PROPERTIES = BlockProperties.builder()
		.hardness(5.0F)
		.requiresCorrectTool()
		.doesNotSuffocate()
		.build();
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(5.0F)
		.doesNotSuffocate()
		.build();
	private static final BlockShape BODY = merge(column(8, 4, 6), column(6, 6, 13));
	private static final BlockShape CEILING = merge(BODY, column(2, 13, 16));
	private static final Map<Direction, BlockShape> FLOOR = rotateHorizontal(box(0, 0, 4, 16, 16, 12));
	private static final Map<Direction, BlockShape> SINGLE_WALL = rotateHorizontal(merge(BODY, box(7, 13, 0, 9, 15, 13)));
	private static final Map<Direction, BlockShape> DOUBLE_WALL = rotateHorizontal(merge(BODY, box(7, 13, 0, 9, 15, 16)));

	static boolean appliesTo(Material material) {
		return material == Material.BELL;
	}

	BellBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_21_4) {
			return LEGACY_PROPERTIES;
		}
		return super.properties(protocolVersion);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(BELL_ATTACHMENT, BellAttachment.FLOOR);
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
		if (builder.protocolVersion() >= VER_1_15) {
			builder.add(POWERED, false);
		}
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		Direction facing = state.property(HORIZONTAL_FACING);
		switch (state.property(BELL_ATTACHMENT)) {
			case CEILING: return CEILING;
			case SINGLE_WALL: return SINGLE_WALL.get(facing);
			case DOUBLE_WALL: return DOUBLE_WALL.get(facing);
			default: return FLOOR.get(facing);
		}
	}
}

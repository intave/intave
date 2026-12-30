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
import de.jpx3.intave.share.Axis;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.RailShape;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.shape.BlockShapes.height;
import static de.jpx3.intave.block.shape.BlockShapes.originCube;
import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static de.jpx3.intave.version.ProtocolVersions.*;

public abstract class BaseRailBlock extends Block {
	private static final BlockShape FLAT = height(2);
	private static final BlockShape ASCENDING = height(8);
	private static final BlockShape ASCENDING_1_8 = height(10);
	private static final BlockShape ASCENDING_1_9 = height(2.5);

	BaseRailBlock(Material material, BlockProperties properties, StateDefinition definition) {
		super(material, properties, definition);
	}

	@Override
	public BlockState stateForPlacement(BlockPlaceContext context) {
		RailShape shape = context.horizontalDirection().axis() == Axis.X_AXIS ? RailShape.EAST_WEST : RailShape.NORTH_SOUTH;
		BlockState state = super.stateForPlacement(context);
		return state.withProperty(state.property(RAIL_SHAPE) == null ? RAIL_SHAPE_STRAIGHT : RAIL_SHAPE, shape);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(POWERED, false);
		builder.add(RAIL_SHAPE_STRAIGHT, RailShape.NORTH_SOUTH);
		if (builder.protocolVersion() >= VER_1_17) {
			builder.add(WATERLOGGED, false);
		}
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState()
			.withProperty(RAIL_SHAPE_STRAIGHT, RAIL_SHAPE_STRAIGHT.possibleValues().get(metadata & 7))
			.withProperty(POWERED, (metadata & 8) != 0);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		if (user.protocolVersion() < VER_1_8 && Boolean.TRUE.equals(state.property(POWERED))) {
			return FLAT;
		}
		RailShape shape = state.property(RAIL_SHAPE);
		if (shape == null) {
			shape = state.property(RAIL_SHAPE_STRAIGHT);
		}
		switch (shape) {
			case ASCENDING_EAST:
			case ASCENDING_WEST:
			case ASCENDING_NORTH:
			case ASCENDING_SOUTH:
				return ascending(user.protocolVersion());
			default:
				return FLAT;
		}
	}

	private static BlockShape ascending(int protocol) {
		if (protocol < VER_1_9) {
			return ASCENDING_1_8;
		}
		if (protocol < VER_1_10) {
			return ASCENDING_1_9;
		}
		return protocol < VER_1_11 ? originCube() : ASCENDING;
	}
}

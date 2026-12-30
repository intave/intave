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
import de.jpx3.intave.block.shape.ShapeCacheBehavior;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static de.jpx3.intave.version.ProtocolVersions.*;

public abstract class CrossCollisionBlock extends Block {
	CrossCollisionBlock(Material material, BlockProperties properties, StateDefinition definition) {
		super(material, properties, definition);
	}

	@Override
	public ShapeCacheBehavior shapeCacheBehavior(int protocolVersion) {
		return protocolVersion < VER_1_13 ? ShapeCacheBehavior.NEIGHBORS : ShapeCacheBehavior.STATE;
	}

	@Override
	public BlockState stateForPlacement(BlockPlaceContext context) {
		BlockState state = super.stateForPlacement(context);
		if (context.user.protocolVersion() < VER_1_13) {
			return state;
		}
		World world = context.user.blocks();
		BlockPosition position = context.position;
		return connectedState(state, context,
			connectsTo(context.user, world, position.north(), Direction.NORTH),
			connectsTo(context.user, world, position.east(), Direction.EAST),
			connectsTo(context.user, world, position.south(), Direction.SOUTH),
			connectsTo(context.user, world, position.west(), Direction.WEST));
	}

	protected BlockState connectedState(
		BlockState state, BlockPlaceContext context, boolean north, boolean east, boolean south, boolean west
	) {
		return state.withProperty(NORTH, north).withProperty(EAST, east).withProperty(SOUTH, south).withProperty(WEST, west);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(NORTH, false);
		builder.add(EAST, false);
		builder.add(SOUTH, false);
		builder.add(WEST, false);
		if (!builder.isLegacy()) {
			builder.add(WATERLOGGED, false);
		}
	}

	protected final BlockShape connectedShape(
		User user, HorizontalShapes shapes, BlockState state, World world, BlockPosition position
	) {
		if (user.protocolVersion() >= VER_1_13) {
			return shapes.get(state.property(NORTH), state.property(EAST), state.property(SOUTH), state.property(WEST));
		}
		return shapes.get(
			connectsTo(user, world, position.north(), Direction.NORTH),
			connectsTo(user, world, position.east(), Direction.EAST),
			connectsTo(user, world, position.south(), Direction.SOUTH),
			connectsTo(user, world, position.west(), Direction.WEST)
		);
	}

	private boolean connectsTo(User user, World world, BlockPosition position, Direction side) {
		int protocol = user.protocolVersion();
		BlockState neighbor = world.stateAt(position);
		Block block = neighbor.block();
		if (block instanceof CrossCollisionBlock) {
			return connectsTo((CrossCollisionBlock) block);
		}
		boolean pane = this instanceof IronBarsBlock;
		if (block instanceof FenceGateBlock) {
			return !pane && (protocol < VER_1_12 || neighbor.property(HORIZONTAL_FACING).axis() != side.axis());
		}
		if (block instanceof StairBlock) {
			return protocol >= VER_1_12 && neighbor.property(HORIZONTAL_FACING) == side.getOpposite();
		}
		if (block instanceof TransparentBlock || block instanceof StainedGlassBlock) {
			return pane;
		}
		if (block instanceof BeaconBlock || block instanceof ChorusFlowerBlock || block instanceof FarmlandBlock
			|| block instanceof PistonBaseBlock || block instanceof ShulkerBoxBlock) {
			return false;
		}
		if (block instanceof LeavesBlock || block instanceof CarvedPumpkinBlock
			|| block instanceof PumpkinBlock || neighbor.material() == Material.MELON) {
			return pane && protocol < VER_1_12;
		}
		switch (neighbor.material()) {
			case SOUL_SAND:
				return true;
			case END_PORTAL_FRAME:
				return !pane && protocol < VER_1_9;
			case BARRIER:
			case ICE:
			case FROSTED_ICE:
				return protocol >= VER_1_12 ? neighbor.material() == Material.FROSTED_ICE : pane && protocol >= VER_1_9;
			case GLOWSTONE:
			case SEA_LANTERN:
				return pane && protocol < VER_1_12;
			case TNT:
				return pane || protocol >= VER_1_12;
			case SLIME_BLOCK:
			case SPAWNER:
				return !pane || protocol >= VER_1_9;
			default:
				return neighbor.collisionShape(user, world, position).isCubic();
		}
	}

	protected abstract boolean connectsTo(CrossCollisionBlock other);
}

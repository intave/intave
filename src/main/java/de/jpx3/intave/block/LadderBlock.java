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

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.math.SinusCache;
import de.jpx3.intave.share.Axis;
import de.jpx3.intave.share.AxisDirection;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.block.shape.BlockShapes.rotateHorizontal;
import static de.jpx3.intave.block.state.property.BlockStateProperties.HORIZONTAL_FACING;
import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;
import static de.jpx3.intave.version.ProtocolVersions.*;

public final class LadderBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(0.4F)
		.climbable()
		.doesNotSuffocate()
		.build();
	private static final Map<Direction, BlockShape> MODERN = rotateHorizontal(box(0, 0, 13, 16, 16, 16));
	private static final Map<Direction, BlockShape> LEGACY = rotateHorizontal(box(0, 0, 14, 16, 16, 16));

	static boolean appliesTo(Material material) {
		return material == Material.LADDER;
	}

	LadderBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public @Nullable BlockState stateForPlacement(BlockPlaceContext context) {
		int protocol = context.user.protocolVersion();
		Direction clickedSide = context.face.getOpposite();
		if (protocol >= VER_1_13 && !context.replacingClicked) {
			BlockState clicked = context.neighbor(clickedSide);
			if (clicked.block() == this && clicked.property(HORIZONTAL_FACING) == context.face) {
				return null;
			}
		}
		BlockState state = super.stateForPlacement(context);
		// Older clients also check block-specific restrictions such as redstone power.
		if (protocol < VER_1_16) {
			Direction facing = context.face.axis().isHorizontal() ? context.face : context.horizontalDirection().getOpposite();
			return state.withProperty(HORIZONTAL_FACING, facing);
		}
		if (!context.replacingClicked && clickedSide.axis().isHorizontal() && canAttachTo(context, clickedSide)) {
			return state.withProperty(HORIZONTAL_FACING, context.face);
		}

		// The horizontal part of Direction.orderedByNearest is independent of pitch.
		float yaw = -context.user.meta().movement().rotationYaw() * (float) (Math.PI / 180.0);
		float x = protocol >= VER_1_21_11 ? SinusCache.modernSin(yaw, protocol >= VER_26_4) : SinusCache.sin(yaw, false);
		float z = protocol >= VER_1_21_11 ? SinusCache.modernCos(yaw, protocol >= VER_26_4) : SinusCache.cos(yaw, false);
		Direction axisX = x > 0 ? Direction.EAST : Direction.WEST;
		Direction axisZ = z > 0 ? Direction.SOUTH : Direction.NORTH;
		boolean xFirst = Math.abs(x) > Math.abs(z);
		Direction first = xFirst ? axisX : axisZ;
		Direction second = xFirst ? axisZ : axisX;
		for (Direction side : new Direction[]{first, second, second.getOpposite(), first.getOpposite()}) {
			if ((context.replacingClicked || side != clickedSide) && canAttachTo(context, side)) {
				return state.withProperty(HORIZONTAL_FACING, side.getOpposite());
			}
		}
		return null;
	}

	private boolean canAttachTo(BlockPlaceContext context, Direction side) {
		BlockState neighbor = context.neighbor(side);
		Block block = neighbor.block();
		if (neighbor.material().isAir() || block instanceof LeavesBlock || block instanceof ChorusFlowerBlock) {
			return false;
		}
		if (block instanceof HoneyBlock || block instanceof SoulSandBlock || neighbor.material() == Material.MUD) {
			return true;
		}
		BlockPosition position = context.position.offset(side);
		World world = context.user.blocks();
		BlockShape shape = block instanceof SnowLayerBlock ? neighbor.outlineShape(context.user, world, position)
			: neighbor.collisionShape(context.user, world, position);
		if (shape.isEmpty()) {
			return false;
		}
		if (shape.isCubic()) {
			return true;
		}
		// Project the touching boxes onto the wall so a stair's full back can support a ladder.
		Axis axis = side.axis();
		double slice = side.axisDirection() == AxisDirection.POSITIVE ? 1.0E-7 : 1.0 - 1.0E-7;
		List<BoundingBox> face = new ArrayList<>();
		for (BoundingBox box : shape.elementaryBoxes()) {
			if (box.min(axis) <= slice && box.max(axis) > slice) {
				face.add(axis == Axis.X_AXIS
					? BoundingBox.fromLocalBounds(0, box.minY, box.minZ, 1, box.maxY, box.maxZ)
					: BoundingBox.fromLocalBounds(box.minX, box.minY, 0, box.maxX, box.maxY, 1));
			}
		}
		return BlockShapes.optimizedMerge(face).isCubic();
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
		if (!builder.isLegacy()) {
			builder.add(WATERLOGGED, false);
		}
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(HORIZONTAL_FACING, Direction.getFront(metadata));
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		Map<Direction, BlockShape> shapes = user.protocolVersion() >= VER_1_9 ? MODERN : LEGACY;
		return shapes.get(state.property(HORIZONTAL_FACING));
	}
}

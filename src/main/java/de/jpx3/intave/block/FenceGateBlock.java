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

import java.util.Map;

import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.block.shape.BlockShapes.emptyShape;
import static de.jpx3.intave.block.shape.BlockShapes.rotateHorizontal;
import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_9;

public final class FenceGateBlock extends Block {
	private static final BlockProperties PROPERTIES = BlockProperties.builder()
		.hardness(2.0F)
		.doesNotSuffocate()
		.build();
	private static final Map<Direction, BlockShape> SHAPES = rotateHorizontal(box(0, 0, 6, 16, 16, 10));
	private static final Map<Direction, BlockShape> LOW_SHAPES = rotateHorizontal(box(0, 0, 6, 16, 13, 10));
	private static final Map<Direction, BlockShape> COLLISION = rotateHorizontal(box(0, 0, 6, 16, 24, 10));

	static boolean appliesTo(Material material) {
		return material.name().endsWith("_FENCE_GATE");
	}

	FenceGateBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES, definition);
	}

	@Override
	public ShapeCacheBehavior shapeCacheBehavior(int protocolVersion) {
		return protocolVersion >= VER_1_9 && protocolVersion < VER_1_13 ? ShapeCacheBehavior.NEIGHBORS : ShapeCacheBehavior.STATE;
	}

	@Override
	public boolean interact(User user, BlockState state, BlockPosition position, int sequence) {
		boolean open = state.property(OPEN);
		Direction facing = Direction.fromAngle(user.meta().movement().rotationYaw());
		if (!open && state.property(HORIZONTAL_FACING) == facing.getOpposite()) {
			state = state.withProperty(HORIZONTAL_FACING, facing);
		}
		user.predictBlock(position, state.withProperty(OPEN, !open), sequence);
		return true;
	}

	@Override
	public BlockState stateForPlacement(BlockPlaceContext context) {
		Direction facing = context.horizontalDirection();
		boolean inWall = context.neighbor(facing.rotateY()).block() instanceof WallBlock
			|| context.neighbor(facing.rotateYCCW()).block() instanceof WallBlock;
		return defaultBlockState().withProperty(HORIZONTAL_FACING, facing).withProperty(IN_WALL, inWall);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
		builder.add(IN_WALL, false);
		builder.add(OPEN, false);
		builder.add(POWERED, false);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState()
			.withProperty(HORIZONTAL_FACING, Direction.getHorizontal(metadata & 3))
			.withProperty(OPEN, (metadata & 4) != 0)
			.withProperty(POWERED, (metadata & 8) != 0);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		Direction facing = state.property(HORIZONTAL_FACING);
		boolean inWall = state.property(IN_WALL);
		int protocol = user.protocolVersion();
		if (protocol >= VER_1_9 && protocol < VER_1_13) {
			inWall = world.stateAt(position.offset(facing.rotateY())).block() instanceof WallBlock
				|| world.stateAt(position.offset(facing.rotateYCCW())).block() instanceof WallBlock;
		}
		return (inWall ? LOW_SHAPES : SHAPES).get(facing);
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		if (state.property(OPEN)) {
			return emptyShape();
		}
		if (user.protocolVersion() < VER_1_8 && state.property(POWERED)) {
			return COLLISION.get(Direction.EAST);
		}
		return COLLISION.get(state.property(HORIZONTAL_FACING));
	}
}

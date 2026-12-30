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
import de.jpx3.intave.share.DoorHingeSide;
import de.jpx3.intave.share.DoubleBlockHalf;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import java.util.Map;

import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.block.shape.BlockShapes.rotateHorizontal;
import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_4;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_9;

public class DoorBlock extends Block {
	private static final BlockProperties LEGACY_IRON = BlockProperties.builder()
		.hardness(5.0F)
		.requiresCorrectTool()
		.doesNotSuffocate()
		.build();
	private static final BlockProperties LEGACY_COPPER = BlockProperties.builder()
		.hardness(3.0F)
		.requiresCorrectTool()
		.doesNotSuffocate()
		.build();
	private static final Map<Direction, BlockShape> SHAPES = rotateHorizontal(box(0, 0, 13, 16, 16, 16));

	static boolean appliesTo(Material material) {
		return material.name().endsWith("_DOOR") && !WeatheringCopperDoorBlock.appliesTo(material);
	}

	private static BlockProperties propertiesFor(Material material) {
		if (material == Material.IRON_DOOR) {
			return BlockProperties.builder().hardness(5.0F).doesNotSuffocate().build();
		}
		return BlockProperties.builder().hardness(3.0F).doesNotSuffocate().build();
	}

	DoorBlock(Material material, StateDefinition definition) {
		this(material, propertiesFor(material), definition);
	}

	DoorBlock(Material material, BlockProperties properties, StateDefinition definition) {
		super(material, properties, definition);
	}

	@Override
	public ShapeCacheBehavior shapeCacheBehavior(int protocolVersion) {
		return protocolVersion < VER_1_13 ? ShapeCacheBehavior.NEIGHBORS : ShapeCacheBehavior.STATE;
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_21_4 && material() == Material.IRON_DOOR) {
			return LEGACY_IRON;
		}
		if (protocolVersion < VER_1_21_4 && material().name().endsWith("COPPER_DOOR")) {
			return LEGACY_COPPER;
		}
		return super.properties(protocolVersion);
	}

	@Override
	public boolean interact(User user, BlockState state, BlockPosition position, int sequence) {
		if (material() == Material.IRON_DOOR) {
			return false;
		}
		boolean upper = state.property(DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER;
		BlockPosition otherPos = position.offset(upper ? Direction.DOWN : Direction.UP);
		BlockState other = user.world().stateAt(otherPos);
		boolean paired = other.block() == this && other.property(DOUBLE_BLOCK_HALF) != state.property(DOUBLE_BLOCK_HALF);
		// Before flattening the upper half has no open bit. Its shape reads the lower half.
		if (user.protocolVersion() < VER_1_13) {
			if (!upper || paired) {
				BlockState lower = upper ? other : state;
				user.predictBlock(upper ? otherPos : position, lower.withProperty(OPEN, !lower.property(OPEN)), sequence);
			}
			return true;
		}
		boolean open = !state.property(OPEN);
		user.predictBlock(position, state.withProperty(OPEN, open), sequence);
		if (paired) {
			user.predictBlock(otherPos, other.withProperty(OPEN, open), sequence);
		}
		return true;
	}

	@Override
	public BlockState stateForPlacement(BlockPlaceContext context) {
		return defaultBlockState().withProperty(HORIZONTAL_FACING, context.horizontalDirection());
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
		builder.add(DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER);
		builder.add(DOOR_HINGE, DoorHingeSide.LEFT);
		builder.add(OPEN, false);
		builder.add(POWERED, false);
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		if ((metadata & 8) != 0) {
			return defaultBlockState()
				.withProperty(DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER)
				.withProperty(DOOR_HINGE, (metadata & 1) != 0 ? DoorHingeSide.RIGHT : DoorHingeSide.LEFT)
				.withProperty(POWERED, (metadata & 2) != 0);
		}
		return defaultBlockState()
			.withProperty(HORIZONTAL_FACING, legacyFacing(metadata))
			.withProperty(OPEN, (metadata & 4) != 0);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		int protocol = user.protocolVersion();
		if (protocol >= VER_1_13) {
			return shape(state.property(HORIZONTAL_FACING), state.property(OPEN), state.property(DOOR_HINGE) == DoorHingeSide.RIGHT);
		}
		boolean bottom = state.property(DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER;
		BlockState lower = bottom ? state : world.stateAt(position.down());
		BlockState upper = bottom ? world.stateAt(position.up()) : state;
		if (protocol < VER_1_9) {
			// These clients read the adjacent metadata bits even if the other half was missing.
			int adjacent = adjacentData(protocol, bottom ? upper : lower);
			if (bottom) {
				return shape(state.property(HORIZONTAL_FACING), state.property(OPEN), (adjacent & 1) != 0);
			}
			return shape(legacyFacing(adjacent), (adjacent & 4) != 0, state.property(DOOR_HINGE) == DoorHingeSide.RIGHT);
		}
		if (lower.material() != material() || lower.property(DOUBLE_BLOCK_HALF) != DoubleBlockHalf.LOWER) {
			return SHAPES.get(Direction.NORTH);
		}
		boolean right = upper.material() == material() && upper.property(DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER
			&& upper.property(DOOR_HINGE) == DoorHingeSide.RIGHT;
		return shape(lower.property(HORIZONTAL_FACING), lower.property(OPEN), right);
	}

	private static Direction legacyFacing(int data) {
		return Direction.getHorizontal((data + 3) & 3);
	}

	private static int adjacentData(int protocol, BlockState neighbor) {
		BlockRegistry registry = Blocks.forProtocol(protocol);
		if (registry.get(neighbor.block().material()) != neighbor.block()) {
			return 0;
		}
		// 1.8 reads metadata back from the decoded state. Pots and upper plants lose the original low bits.
		if (protocol == VER_1_8) {
			if (neighbor.block() instanceof FlowerPotBlock) {
				return 0;
			}
			if (neighbor.block() instanceof DoublePlantBlock && neighbor.property(DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) {
				return 8 | Direction.NORTH.getHorizontalIndex();
			}
		}
		return registry.legacyVariantId(neighbor);
	}

	private static BlockShape shape(Direction facing, boolean open, boolean rightHinge) {
		if (open) {
			facing = rightHinge ? facing.rotateYCCW() : facing.rotateY();
		}
		return SHAPES.get(facing);
	}
}

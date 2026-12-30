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
import de.jpx3.intave.share.WallSide;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.block.shape.BlockShapes.column;
import static de.jpx3.intave.block.shape.BlockShapes.emptyShape;
import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_15;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_16;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_9;

public final class WallBlock extends CrossCollisionBlock {
	private static final BlockProperties LEGACY_PROPERTIES = BlockProperties.builder()
		.hardness(0.8F)
		.requiresCorrectTool()
		.doesNotSuffocate()
		.build();
	private static final BlockShape LOW_ARM = box(5, 0, 0, 11, 14, 11);
	private static final BlockShape TALL_ARM = box(5, 0, 0, 11, 16, 11);
	private static final BlockShape COLLISION_ARM = box(5, 0, 0, 11, 24, 11);
	private static final HorizontalShapes WITH_POST = new HorizontalShapes(column(8, 0, 16), LOW_ARM, TALL_ARM);
	private static final HorizontalShapes WITHOUT_POST = new HorizontalShapes(emptyShape(), LOW_ARM, TALL_ARM);
	private static final HorizontalShapes POST_COLLISION = new HorizontalShapes(column(8, 0, 24), COLLISION_ARM);
	private static final HorizontalShapes ARM_COLLISION = new HorizontalShapes(emptyShape(), COLLISION_ARM);
	private static final BlockShape LEGACY_CENTER = box(8, 0, 8, 8, 24, 8);
	private static final HorizontalShapes LEGACY_SHORT = legacyShapes(16, 13);
	private static final HorizontalShapes LEGACY = legacyShapes(16, 14);
	private static final HorizontalShapes LEGACY_COLLISION = legacyShapes(24, 24);

	static boolean appliesTo(Material material) {
		return material.name().endsWith("_WALL");
	}

	private static BlockProperties propertiesFor(Material material) {
		switch (material) {
			case COBBLESTONE_WALL:
			case MOSSY_COBBLESTONE_WALL:
			case BRICK_WALL:
			case NETHER_BRICK_WALL:
			case RED_NETHER_BRICK_WALL:
			case POLISHED_BLACKSTONE_WALL:
				return BlockProperties.builder().hardness(2.0F).requiresCorrectTool().doesNotSuffocate().build();
			case COBBLED_DEEPSLATE_WALL:
			case POLISHED_DEEPSLATE_WALL:
			case DEEPSLATE_TILE_WALL:
			case DEEPSLATE_BRICK_WALL:
				return BlockProperties.builder().hardness(3.5F).requiresCorrectTool().doesNotSuffocate().build();
			case CALCITE_WALL:
			case POLISHED_CALCITE_WALL:
			case POLISHED_CALCITE_BRICK_WALL:
				return BlockProperties.builder().hardness(0.75F).requiresCorrectTool().doesNotSuffocate().build();
			case RED_SANDSTONE_WALL:
			case SANDSTONE_WALL:
				return BlockProperties.builder().hardness(0.8F).requiresCorrectTool().doesNotSuffocate().build();
			case SNOW_BRICK_WALL:
				return BlockProperties.builder().hardness(0.6F).requiresCorrectTool().doesNotSuffocate().build();
			case PACKED_ICE_BRICK_WALL:
				return BlockProperties.builder().hardness(0.5F).requiresCorrectTool().doesNotSuffocate().build();
			case END_STONE_BRICK_WALL:
				return BlockProperties.builder().hardness(3.0F).requiresCorrectTool().doesNotSuffocate().build();
			default:
				return BlockProperties.builder().hardness(1.5F).requiresCorrectTool().doesNotSuffocate().build();
		}
	}

	WallBlock(Material material, StateDefinition definition) {
		super(material, propertiesFor(material), definition);
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_15 && material() == Material.END_STONE_BRICK_WALL) {
			return LEGACY_PROPERTIES;
		}
		return super.properties(protocolVersion);
	}

	@Override
	protected BlockState connectedState(
		BlockState state, BlockPlaceContext context, boolean north, boolean east, boolean south, boolean west
	) {
		BlockState above = context.neighbor(Direction.UP);
		boolean covered = above.collisionShape(context.user, context.user.blocks(), context.position.up()).isCubic();
		boolean straight = (north && south && !east && !west) || (east && west && !north && !south);
		if (state.property(NORTH_WALL) == null) {
			return super.connectedState(state, context, north, east, south, west)
				.withProperty(UP, !straight || !above.material().isAir());
		}
		WallSide side = covered ? WallSide.TALL : WallSide.LOW;
		boolean postAbove = above.block() instanceof WallBlock && Boolean.TRUE.equals(above.property(UP));
		return state.withProperty(UP, postAbove || (!straight && !(covered && north && east && south && west)))
			.withProperty(NORTH_WALL, north ? side : WallSide.NONE)
			.withProperty(EAST_WALL, east ? side : WallSide.NONE)
			.withProperty(SOUTH_WALL, south ? side : WallSide.NONE)
			.withProperty(WEST_WALL, west ? side : WallSide.NONE);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		if (builder.protocolVersion() < VER_1_16) {
			builder.add(NORTH, false);
			builder.add(EAST, false);
			builder.add(SOUTH, false);
			builder.add(WEST, false);
		} else {
			builder.add(NORTH_WALL, WallSide.NONE);
			builder.add(EAST_WALL, WallSide.NONE);
			builder.add(SOUTH_WALL, WallSide.NONE);
			builder.add(WEST_WALL, WallSide.NONE);
		}
		builder.add(UP, !builder.isLegacy());
		if (!builder.isLegacy()) {
			builder.add(WATERLOGGED, false);
		}
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		int protocol = user.protocolVersion();
		if (protocol < VER_1_13) {
			HorizontalShapes shapes = protocol < VER_1_9 ? LEGACY_SHORT : LEGACY;
			return connectedShape(user, shapes, state, world, position);
		}
		HorizontalShapes shapes = state.property(UP) ? WITH_POST : WITHOUT_POST;
		if (state.property(NORTH_WALL) == null) {
			return connectedShape(user, shapes, state, world, position);
		}
		return shapes.get(
			state.property(NORTH_WALL), state.property(EAST_WALL), state.property(SOUTH_WALL), state.property(WEST_WALL)
		);
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		int protocol = user.protocolVersion();
		if (protocol < VER_1_13) {
			return connectedShape(user, LEGACY_COLLISION, state, world, position);
		}
		HorizontalShapes shapes = state.property(UP) ? POST_COLLISION : ARM_COLLISION;
		if (state.property(NORTH_WALL) == null) {
			BlockShape shape = connectedShape(user, shapes, state, world, position);
			return shape.isEmpty() ? LEGACY_CENTER : shape;
		}
		return shapes.get(
			state.property(NORTH_WALL) != WallSide.NONE, state.property(EAST_WALL) != WallSide.NONE,
			state.property(SOUTH_WALL) != WallSide.NONE, state.property(WEST_WALL) != WallSide.NONE
		);
	}

	@Override
	protected boolean connectsTo(CrossCollisionBlock other) {
		return other instanceof WallBlock;
	}

	private static HorizontalShapes legacyShapes(int height, int straightHeight) {
		return new HorizontalShapes((north, east, south, west) -> {
			if (north && south && !east && !west) {
				return box(5, 0, 0, 11, straightHeight, 16);
			}
			if (east && west && !north && !south) {
				return box(0, 0, 5, 16, straightHeight, 11);
			}
			return box(west ? 0 : 4, 0, north ? 0 : 4, east ? 16 : 12, height, south ? 16 : 12);
		});
	}
}

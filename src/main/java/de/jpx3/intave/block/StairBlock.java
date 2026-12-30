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
import de.jpx3.intave.block.shape.ShapeCacheBehavior;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Half;
import de.jpx3.intave.share.StairsShape;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import java.util.EnumMap;
import java.util.Map;

import static de.jpx3.intave.block.shape.BlockShapes.*;
import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_15;

public class StairBlock extends Block {
	private static final BlockProperties LEGACY_PROPERTIES = BlockProperties.builder()
		.hardness(0.8F)
		.requiresCorrectTool()
		.doesNotSuffocate()
		.build();
	private static final Map<StairsShape, Map<Direction, BlockShape>> BOTTOM_SHAPES = shapes(Half.BOTTOM);
	private static final Map<StairsShape, Map<Direction, BlockShape>> TOP_SHAPES = shapes(Half.TOP);

	static boolean appliesTo(Material material) {
		return material.name().endsWith("_STAIRS") && !WeatheringCopperStairBlock.appliesTo(material);
	}

	private static BlockProperties propertiesFor(Material material) {
		if (material.name().endsWith("_WOOL_STAIRS")) {
			return BlockProperties.builder().hardness(0.8F).doesNotSuffocate().build();
		}
		if (material.name().endsWith("_CONCRETE_STAIRS")) {
			return BlockProperties.builder().hardness(1.8F).requiresCorrectTool().doesNotSuffocate().build();
		}
		switch (material) {
			case OAK_STAIRS:
			case SPRUCE_STAIRS:
			case BIRCH_STAIRS:
			case JUNGLE_STAIRS:
			case ACACIA_STAIRS:
			case CHERRY_STAIRS:
			case DARK_OAK_STAIRS:
			case PALE_OAK_STAIRS:
			case MANGROVE_STAIRS:
			case POPLAR_STAIRS:
			case BAMBOO_STAIRS:
			case BAMBOO_MOSAIC_STAIRS:
			case CRIMSON_STAIRS:
			case WARPED_STAIRS:
				return BlockProperties.builder().hardness(2.0F).doesNotSuffocate().build();
			case COBBLESTONE_STAIRS:
			case BRICK_STAIRS:
			case NETHER_BRICK_STAIRS:
			case SMOOTH_RED_SANDSTONE_STAIRS:
			case MOSSY_COBBLESTONE_STAIRS:
			case SMOOTH_SANDSTONE_STAIRS:
			case SMOOTH_QUARTZ_STAIRS:
			case RED_NETHER_BRICK_STAIRS:
			case POLISHED_BLACKSTONE_STAIRS:
				return BlockProperties.builder().hardness(2.0F).requiresCorrectTool().doesNotSuffocate().build();
			case END_STONE_BRICK_STAIRS:
			case WAXED_CUT_COPPER_STAIRS:
			case WAXED_EXPOSED_CUT_COPPER_STAIRS:
			case WAXED_WEATHERED_CUT_COPPER_STAIRS:
			case WAXED_OXIDIZED_CUT_COPPER_STAIRS:
				return BlockProperties.builder().hardness(3.0F).requiresCorrectTool().doesNotSuffocate().build();
			case COBBLED_DEEPSLATE_STAIRS:
			case POLISHED_DEEPSLATE_STAIRS:
			case DEEPSLATE_TILE_STAIRS:
			case DEEPSLATE_BRICK_STAIRS:
				return BlockProperties.builder().hardness(3.5F).requiresCorrectTool().doesNotSuffocate().build();
			case SANDSTONE_STAIRS:
			case QUARTZ_STAIRS:
			case RED_SANDSTONE_STAIRS:
				return BlockProperties.builder().hardness(0.8F).requiresCorrectTool().doesNotSuffocate().build();
			case CALCITE_STAIRS:
			case POLISHED_CALCITE_STAIRS:
			case POLISHED_CALCITE_BRICK_STAIRS:
				return BlockProperties.builder().hardness(0.75F).requiresCorrectTool().doesNotSuffocate().build();
			case SNOW_BRICK_STAIRS:
				return BlockProperties.builder().hardness(0.6F).requiresCorrectTool().doesNotSuffocate().build();
			case PACKED_ICE_BRICK_STAIRS:
				return BlockProperties.builder().hardness(0.5F).requiresCorrectTool().doesNotSuffocate().build();
			default:
				return BlockProperties.builder().hardness(1.5F).requiresCorrectTool().doesNotSuffocate().build();
		}
	}

	StairBlock(Material material, StateDefinition definition) {
		this(material, propertiesFor(material), definition);
	}

	StairBlock(Material material, BlockProperties properties, StateDefinition definition) {
		super(material, properties, definition);
	}

	@Override
	public ShapeCacheBehavior shapeCacheBehavior(int protocolVersion) {
		return protocolVersion < VER_1_13 ? ShapeCacheBehavior.NEIGHBORS : ShapeCacheBehavior.STATE;
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_15 && material() == Material.END_STONE_BRICK_STAIRS) {
			return LEGACY_PROPERTIES;
		}
		return super.properties(protocolVersion);
	}

	@Override
	public BlockState stateForPlacement(BlockPlaceContext context) {
		BlockState state = super.stateForPlacement(context)
			.withProperty(HORIZONTAL_FACING, context.horizontalDirection())
			.withProperty(HALF, context.topHalf() ? Half.TOP : Half.BOTTOM);
		return state.withProperty(STAIRS_SHAPE, corner(state, context.user.blocks(), context.position));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(HORIZONTAL_FACING, Direction.NORTH);
		builder.add(HALF, Half.BOTTOM);
		builder.add(STAIRS_SHAPE, StairsShape.STRAIGHT);
		if (!builder.isLegacy()) {
			builder.add(WATERLOGGED, false);
		}
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState()
			.withProperty(HORIZONTAL_FACING, Direction.getFront(5 - (metadata & 3)))
			.withProperty(HALF, (metadata & 4) != 0 ? Half.TOP : Half.BOTTOM);
	}

	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		if (user.protocolVersion() < VER_1_13) {
			return originCube();
		}
		return shape(state, state.property(STAIRS_SHAPE));
	}

	@Override
	public BlockShape collisionShape(User user, BlockState state, World world, BlockPosition position) {
		StairsShape corner = user.protocolVersion() < VER_1_13
			? corner(state, world, position) : state.property(STAIRS_SHAPE);
		return shape(state, corner);
	}

	private static BlockShape shape(BlockState state, StairsShape corner) {
		return (state.property(HALF) == Half.TOP ? TOP_SHAPES : BOTTOM_SHAPES)
			.get(corner).get(state.property(HORIZONTAL_FACING));
	}

	private static Map<StairsShape, Map<Direction, BlockShape>> shapes(Half half) {
		BlockShape slab = half == Half.BOTTOM ? height(8) : box(0, 8, 0, 16, 16, 16);
		int y = half == Half.BOTTOM ? 8 : 0;
		BlockShape step = box(0, y, 0, 16, y + 8, 8);
		Map<StairsShape, Map<Direction, BlockShape>> shapes = new EnumMap<>(StairsShape.class);
		shapes.put(StairsShape.STRAIGHT, rotateHorizontal(merge(slab, step)));
		shapes.put(StairsShape.OUTER_LEFT, rotateHorizontal(merge(slab, box(0, y, 0, 8, y + 8, 8))));
		shapes.put(StairsShape.OUTER_RIGHT, rotateHorizontal(merge(slab, box(8, y, 0, 16, y + 8, 8))));
		shapes.put(StairsShape.INNER_LEFT, rotateHorizontal(merge(slab, step, box(0, y, 8, 8, y + 8, 16))));
		shapes.put(StairsShape.INNER_RIGHT, rotateHorizontal(merge(slab, step, box(8, y, 8, 16, y + 8, 16))));
		return shapes;
	}

	private static StairsShape corner(BlockState state, World world, BlockPosition position) {
		Direction facing = state.property(HORIZONTAL_FACING);
		Half half = state.property(HALF);
		Direction front = stairFacing(world.stateAt(position.offset(facing)), half);
		if (front != null && front.axis() != facing.axis()
			&& stairFacing(world.stateAt(position.offset(front.getOpposite())), half) != facing) {
			return front == facing.rotateYCCW() ? StairsShape.OUTER_LEFT : StairsShape.OUTER_RIGHT;
		}
		Direction back = stairFacing(world.stateAt(position.offset(facing.getOpposite())), half);
		if (back != null && back.axis() != facing.axis()
			&& stairFacing(world.stateAt(position.offset(back)), half) != facing) {
			return back == facing.rotateYCCW() ? StairsShape.INNER_LEFT : StairsShape.INNER_RIGHT;
		}
		return StairsShape.STRAIGHT;
	}

	private static @Nullable Direction stairFacing(BlockState neighbor, Half half) {
		if (neighbor.block() instanceof StairBlock && neighbor.property(HALF) == half) {
			return neighbor.property(HORIZONTAL_FACING);
		}
		return null;
	}
}

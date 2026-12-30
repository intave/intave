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
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.SlabType;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;

import static de.jpx3.intave.block.shape.BlockShapes.box;
import static de.jpx3.intave.block.shape.BlockShapes.height;
import static de.jpx3.intave.block.shape.BlockShapes.originCube;
import static de.jpx3.intave.block.state.property.BlockStateProperties.SLAB_TYPE;
import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_15;

public class SlabBlock extends Block {
	private static final BlockProperties LEGACY_PROPERTIES = BlockProperties.builder()
		.hardness(0.8F)
		.requiresCorrectTool()
		.doesNotSuffocate()
		.build();
	private static final BlockShape LOWER = height(8);
	private static final BlockShape UPPER = box(0, 8, 0, 16, 16, 16);

	static boolean appliesTo(Material material) {
		return material.name().endsWith("_SLAB") && !WeatheringCopperSlabBlock.appliesTo(material);
	}

	private static BlockProperties propertiesFor(Material material) {
		if (material.name().endsWith("_WOOL_SLAB")) {
			return BlockProperties.builder().hardness(0.8F).doesNotSuffocate().build();
		}
		if (material.name().endsWith("_CONCRETE_SLAB")) {
			return BlockProperties.builder().hardness(1.8F).requiresCorrectTool().doesNotSuffocate().build();
		}
		switch (material) {
			case STONE_SLAB:
			case SANDSTONE_SLAB:
			case CUT_SANDSTONE_SLAB:
			case PETRIFIED_OAK_SLAB:
			case COBBLESTONE_SLAB:
			case BRICK_SLAB:
			case STONE_BRICK_SLAB:
			case NETHER_BRICK_SLAB:
			case QUARTZ_SLAB:
			case RED_SANDSTONE_SLAB:
			case CUT_RED_SANDSTONE_SLAB:
			case SMOOTH_STONE_SLAB:
			case PURPUR_SLAB:
			case SMOOTH_RED_SANDSTONE_SLAB:
			case MOSSY_COBBLESTONE_SLAB:
			case SMOOTH_SANDSTONE_SLAB:
			case SMOOTH_QUARTZ_SLAB:
			case RED_NETHER_BRICK_SLAB:
			case BLACKSTONE_SLAB:
			case POLISHED_BLACKSTONE_BRICK_SLAB:
			case POLISHED_BLACKSTONE_SLAB:
				return BlockProperties.builder().hardness(2.0F).requiresCorrectTool().doesNotSuffocate().build();
			case OAK_SLAB:
			case SPRUCE_SLAB:
			case BIRCH_SLAB:
			case JUNGLE_SLAB:
			case ACACIA_SLAB:
			case CHERRY_SLAB:
			case DARK_OAK_SLAB:
			case PALE_OAK_SLAB:
			case MANGROVE_SLAB:
			case POPLAR_SLAB:
			case BAMBOO_SLAB:
			case BAMBOO_MOSAIC_SLAB:
			case CRIMSON_SLAB:
			case WARPED_SLAB:
				return BlockProperties.builder().hardness(2.0F).doesNotSuffocate().build();
			case END_STONE_BRICK_SLAB:
			case WAXED_CUT_COPPER_SLAB:
			case WAXED_EXPOSED_CUT_COPPER_SLAB:
			case WAXED_WEATHERED_CUT_COPPER_SLAB:
			case WAXED_OXIDIZED_CUT_COPPER_SLAB:
				return BlockProperties.builder().hardness(3.0F).requiresCorrectTool().doesNotSuffocate().build();
			case COBBLED_DEEPSLATE_SLAB:
			case POLISHED_DEEPSLATE_SLAB:
			case DEEPSLATE_TILE_SLAB:
			case DEEPSLATE_BRICK_SLAB:
				return BlockProperties.builder().hardness(3.5F).requiresCorrectTool().doesNotSuffocate().build();
			case CALCITE_SLAB:
			case POLISHED_CALCITE_SLAB:
			case POLISHED_CALCITE_BRICK_SLAB:
				return BlockProperties.builder().hardness(0.75F).requiresCorrectTool().doesNotSuffocate().build();
			case SNOW_BRICK_SLAB:
				return BlockProperties.builder().hardness(0.6F).requiresCorrectTool().doesNotSuffocate().build();
			case PACKED_ICE_BRICK_SLAB:
				return BlockProperties.builder().hardness(0.5F).requiresCorrectTool().doesNotSuffocate().build();
			default:
				return BlockProperties.builder().hardness(1.5F).requiresCorrectTool().doesNotSuffocate().build();
		}
	}

	SlabBlock(Material material, StateDefinition definition) {
		this(material, propertiesFor(material), definition);
	}

	SlabBlock(Material material, BlockProperties properties, StateDefinition definition) {
		super(material, properties, definition);
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_15 && material() == Material.END_STONE_BRICK_SLAB) {
			return LEGACY_PROPERTIES;
		}
		return super.properties(protocolVersion);
	}

	@Override
	public boolean canWaterlog(BlockState state) {
		return state.property(SLAB_TYPE) != SlabType.DOUBLE && super.canWaterlog(state);
	}

	@Override
	public boolean canReplace(BlockState state, Block placed, @Nullable Direction face, float hitY) {
		SlabType slab = state.property(SLAB_TYPE);
		if (placed != this || slab == SlabType.DOUBLE) {
			return false;
		}
		if (face == null) {
			return true;
		}
		if (slab == SlabType.BOTTOM) {
			return face == Direction.UP || (face.axis().isHorizontal() && hitY > 0.5F);
		}
		return face == Direction.DOWN || (face.axis().isHorizontal() && hitY <= 0.5F);
	}

	@Override
	public BlockState stateForPlacement(BlockPlaceContext context) {
		if (context.present.block() == this) {
			return defaultBlockState().withProperty(SLAB_TYPE, SlabType.DOUBLE);
		}
		return super.stateForPlacement(context).withProperty(SLAB_TYPE, context.topHalf() ? SlabType.TOP : SlabType.BOTTOM);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		builder.add(SLAB_TYPE, SlabType.BOTTOM);
		if (!builder.isLegacy()) {
			builder.add(WATERLOGGED, false);
		}
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		return defaultBlockState().withProperty(SLAB_TYPE, (metadata & 8) != 0 ? SlabType.TOP : SlabType.BOTTOM);
	}


	@Override
	public BlockShape outlineShape(User user, BlockState state, World world, BlockPosition position) {
		switch (state.property(SLAB_TYPE)) {
			case BOTTOM: return LOWER;
			case TOP: return UPPER;
			default: return originCube();
		}
	}
}

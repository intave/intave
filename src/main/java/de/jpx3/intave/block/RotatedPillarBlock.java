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

import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.state.property.BlockStateProperties;
import de.jpx3.intave.block.state.property.Property;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.Axis;

import java.util.EnumSet;

public class RotatedPillarBlock extends Block {
	private static final EnumSet<Material> OTHER_PILLARS = EnumSet.of(
		Material.BAMBOO_BLOCK, Material.MUDDY_MANGROVE_ROOTS, Material.STRIPPED_BAMBOO_BLOCK, Material.BASALT,
		Material.POLISHED_BASALT, Material.BONE_BLOCK, Material.WARPED_STEM, Material.STRIPPED_WARPED_STEM,
		Material.CRIMSON_STEM, Material.STRIPPED_CRIMSON_STEM, Material.DEEPSLATE
	);

	public static final Property<Axis> AXIS = BlockStateProperties.AXIS;

	static boolean appliesTo(Material material) {
		String name = material.name();
		return name.endsWith("_LOG")
			|| name.endsWith("_WOOD")
			|| name.endsWith("_HYPHAE")
			|| name.endsWith("_FROGLIGHT")
			|| name.endsWith("_PILLAR")
			|| OTHER_PILLARS.contains(material);
	}

	public RotatedPillarBlock(Material material, BlockProperties properties) {
		super(material, properties);
	}

	private static BlockProperties propertiesFor(Material material) {
		switch (material) {
			case OCHRE_FROGLIGHT:
			case VERDANT_FROGLIGHT:
			case PEARLESCENT_FROGLIGHT:
				return BlockProperties.builder().hardness(0.3F).build();
			case BASALT:
			case POLISHED_BASALT:
				return BlockProperties.builder().hardness(1.25F).requiresCorrectTool().build();
			case MUDDY_MANGROVE_ROOTS:
				return BlockProperties.builder().hardness(0.7F).build();
			case QUARTZ_PILLAR:
				return BlockProperties.builder().hardness(0.8F).requiresCorrectTool().build();
			case PURPUR_PILLAR:
				return BlockProperties.builder().hardness(1.5F).requiresCorrectTool().build();
			case BONE_BLOCK:
				return BlockProperties.builder().hardness(2.0F).requiresCorrectTool().build();
			case CALCITE_PILLAR:
				return BlockProperties.builder().hardness(0.75F).requiresCorrectTool().build();
			case DEEPSLATE:
				return BlockProperties.builder().hardness(3.0F).requiresCorrectTool().build();
			default:
				return BlockProperties.builder().hardness(2.0F).build();
		}
	}

	RotatedPillarBlock(Material material, StateDefinition definition) {
		this(material, propertiesFor(material), definition);
	}

	RotatedPillarBlock(Material material, BlockProperties properties, StateDefinition definition) {
		super(material, properties, definition);
	}

	@Override
	public BlockState stateForPlacement(BlockPlaceContext context) {
		BlockState state = super.stateForPlacement(context);
		return state.property(AXIS) == null ? state : state.withProperty(AXIS, context.face.axis());
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition builder) {
		if (!builder.isLegacy() || !isBark()) {
			builder.add(AXIS, Axis.Y_AXIS);
		}
	}

	@Override
	protected BlockState getStateFromMeta(int metadata) {
		if (isBark()) {
			return defaultBlockState();
		}
		int axisIndex = material() == Material.QUARTZ_PILLAR ? metadata - 2 : metadata >> 2;
		return defaultBlockState().withProperty(AXIS, axis(axisIndex));
	}

	private boolean isBark() {
		switch (material()) {
			case OAK_WOOD:
			case SPRUCE_WOOD:
			case BIRCH_WOOD:
			case JUNGLE_WOOD:
			case ACACIA_WOOD:
			case DARK_OAK_WOOD:
				return true;
			default:
				return false;
		}
	}

	private static Axis axis(int index) {
		switch (index) {
			case 0: return Axis.Y_AXIS;
			case 1: return Axis.X_AXIS;
			case 2: return Axis.Z_AXIS;
			default: throw new IllegalArgumentException("Invalid axis " + index);
		}
	}
}

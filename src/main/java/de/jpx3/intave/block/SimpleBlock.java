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

import de.jpx3.intave.block.type.Material;

import java.util.EnumMap;
import java.util.Map;

import static de.jpx3.intave.block.type.Material.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_15;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_16;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;

public final class SimpleBlock extends Block {
	private static final BlockProperties LEGACY_GLOWSTONE = BlockProperties.builder().hardness(0.3F).doesNotSuffocate().build();
	private static final BlockProperties LEGACY_BEDROCK = BlockProperties.builder()
		.hardness(-1.0F)
		.requiresCorrectTool()
		.build();
	private static final BlockProperties LEGACY_END_STONE_BRICKS = BlockProperties.builder()
		.hardness(0.8F)
		.requiresCorrectTool()
		.build();
	private static final Map<Material, BlockProperties> PROPERTIES = new EnumMap<>(Material.class);

	static {
		register(BlockProperties.builder().hardness(1.5F).requiresCorrectTool().build(),
			STONE, GRANITE, POLISHED_GRANITE, DIORITE, POLISHED_DIORITE, ANDESITE, POLISHED_ANDESITE, STONE_BRICKS,
			MOSSY_STONE_BRICKS, CRACKED_STONE_BRICKS, CHISELED_STONE_BRICKS, MUD_BRICKS, RESIN_BRICKS,
			CHISELED_RESIN_BRICKS, PRISMARINE, PRISMARINE_BRICKS, DARK_PRISMARINE, PURPUR_BLOCK,
			DEAD_TUBE_CORAL_BLOCK, DEAD_BRAIN_CORAL_BLOCK, DEAD_BUBBLE_CORAL_BLOCK, DEAD_FIRE_CORAL_BLOCK,
			DEAD_HORN_CORAL_BLOCK, BLACKSTONE, POLISHED_BLACKSTONE_BRICKS, CRACKED_POLISHED_BLACKSTONE_BRICKS,
			CHISELED_POLISHED_BLACKSTONE, GILDED_BLACKSTONE, TUFF, POLISHED_TUFF, CHISELED_TUFF, TUFF_BRICKS,
			CHISELED_TUFF_BRICKS, SULFUR, POLISHED_SULFUR, SULFUR_BRICKS, CHISELED_SULFUR, CINNABAR,
			POLISHED_CINNABAR, CINNABAR_BRICKS, CHISELED_CINNABAR, DRIPSTONE_BLOCK
		);
		register(BlockProperties.builder().hardness(0.5F).build(), DIRT, COARSE_DIRT, DRIED_KELP_BLOCK);
		register(BlockProperties.builder().hardness(2.0F).requiresCorrectTool().build(),
			COBBLESTONE, BRICKS, MOSSY_COBBLESTONE, NETHER_BRICKS, SMOOTH_STONE, SMOOTH_SANDSTONE, SMOOTH_QUARTZ,
			SMOOTH_RED_SANDSTONE, RED_NETHER_BRICKS, POLISHED_BLACKSTONE, CHISELED_NETHER_BRICKS,
			CRACKED_NETHER_BRICKS
		);
		register(BlockProperties.builder().hardness(2.0F).build(),
			OAK_PLANKS, SPRUCE_PLANKS, BIRCH_PLANKS, JUNGLE_PLANKS, ACACIA_PLANKS, CHERRY_PLANKS, DARK_OAK_PLANKS,
			PALE_OAK_PLANKS, MANGROVE_PLANKS, POPLAR_PLANKS, BAMBOO_PLANKS, BAMBOO_MOSAIC, CRIMSON_PLANKS,
			WARPED_PLANKS, CHISELED_SOULSHALE
		);
		register(BlockProperties.builder().hardness(-1.0F).build(), BEDROCK);
		register(BlockProperties.builder().hardness(3.0F).requiresCorrectTool().build(),
			LAPIS_BLOCK, GOLD_BLOCK, END_STONE, END_STONE_BRICKS, WAXED_COPPER_BLOCK, WAXED_EXPOSED_COPPER,
			WAXED_WEATHERED_COPPER, WAXED_OXIDIZED_COPPER, WAXED_CUT_COPPER, WAXED_EXPOSED_CUT_COPPER,
			WAXED_WEATHERED_CUT_COPPER, WAXED_OXIDIZED_CUT_COPPER, WAXED_CHISELED_COPPER,
			WAXED_EXPOSED_CHISELED_COPPER, WAXED_WEATHERED_CHISELED_COPPER, WAXED_OXIDIZED_CHISELED_COPPER
		);
		register(BlockProperties.builder().hardness(0.8F).requiresCorrectTool().build(),
			SANDSTONE, CHISELED_SANDSTONE, CUT_SANDSTONE, QUARTZ_BLOCK, CHISELED_QUARTZ_BLOCK, RED_SANDSTONE,
			CHISELED_RED_SANDSTONE, CUT_RED_SANDSTONE, QUARTZ_BRICKS
		);
		register(BlockProperties.builder().hardness(0.8F).build(),
			WHITE_WOOL, ORANGE_WOOL, MAGENTA_WOOL, LIGHT_BLUE_WOOL, YELLOW_WOOL, LIME_WOOL, PINK_WOOL, GRAY_WOOL,
			LIGHT_GRAY_WOOL, CYAN_WOOL, PURPLE_WOOL, BLUE_WOOL, BROWN_WOOL, GREEN_WOOL, RED_WOOL, BLACK_WOOL
		);
		register(BlockProperties.builder().hardness(5.0F).requiresCorrectTool().build(),
			IRON_BLOCK, DIAMOND_BLOCK, EMERALD_BLOCK, COAL_BLOCK, RAW_IRON_BLOCK, RAW_COPPER_BLOCK, RAW_GOLD_BLOCK
		);
		register(BlockProperties.builder().hardness(1.5F).build(), BOOKSHELF);
		register(BlockProperties.builder().hardness(50.0F).requiresCorrectTool().build(),
			OBSIDIAN, NETHERITE_BLOCK
		);
		register(BlockProperties.builder().hardness(0.2F).requiresCorrectTool().build(), SNOW_BLOCK);
		register(BlockProperties.builder().hardness(0.6F).requiresCorrectTool().build(), SNOW_BRICKS);
		register(BlockProperties.builder().hardness(0.6F).build(), CLAY, HONEYCOMB_BLOCK);
		register(BlockProperties.builder().hardness(0.5F).soulSpeedAffected().build(), SOUL_SOIL);
		register(BlockProperties.builder().hardness(0.3F).build(), GLOWSTONE, SEA_LANTERN);
		register(BlockProperties.builder().hardness(1.0F).build(),
			PACKED_MUD, MELON, NETHER_WART_BLOCK, WARPED_WART_BLOCK, SHROOMLIGHT
		);
		register(BlockProperties.DEFAULT, RESIN_BLOCK);
		register(BlockProperties.builder().hardness(1.25F).requiresCorrectTool().build(),
			WHITE_TERRACOTTA, ORANGE_TERRACOTTA, MAGENTA_TERRACOTTA, LIGHT_BLUE_TERRACOTTA, YELLOW_TERRACOTTA,
			LIME_TERRACOTTA, PINK_TERRACOTTA, GRAY_TERRACOTTA, LIGHT_GRAY_TERRACOTTA, CYAN_TERRACOTTA,
			PURPLE_TERRACOTTA, BLUE_TERRACOTTA, BROWN_TERRACOTTA, GREEN_TERRACOTTA, RED_TERRACOTTA,
			BLACK_TERRACOTTA, TERRACOTTA, SMOOTH_BASALT
		);
		register(BlockProperties.builder().hardness(0.5F).friction(0.98F).build(), PACKED_ICE);
		register(BlockProperties.builder().hardness(0.5F).requiresCorrectTool().build(),
			PACKED_ICE_BRICKS, CHISELED_PACKED_ICE
		);
		register(BlockProperties.builder().hardness(1.8F).requiresCorrectTool().build(),
			WHITE_CONCRETE, ORANGE_CONCRETE, MAGENTA_CONCRETE, LIGHT_BLUE_CONCRETE, YELLOW_CONCRETE, LIME_CONCRETE,
			PINK_CONCRETE, GRAY_CONCRETE, LIGHT_GRAY_CONCRETE, CYAN_CONCRETE, PURPLE_CONCRETE, BLUE_CONCRETE,
			BROWN_CONCRETE, GREEN_CONCRETE, RED_CONCRETE, BLACK_CONCRETE
		);
		register(BlockProperties.builder().hardness(2.5F).build(), FLETCHING_TABLE);
		register(BlockProperties.builder().hardness(30.0F).requiresCorrectTool().build(), ANCIENT_DEBRIS);
		register(BlockProperties.builder().hardness(3.5F).requiresCorrectTool().build(),
			LODESTONE, COBBLED_DEEPSLATE, POLISHED_DEEPSLATE, DEEPSLATE_TILES, DEEPSLATE_BRICKS, CHISELED_DEEPSLATE,
			CRACKED_DEEPSLATE_BRICKS, CRACKED_DEEPSLATE_TILES
		);
		register(BlockProperties.builder().hardness(0.75F).requiresCorrectTool().build(),
			CALCITE, POLISHED_CALCITE, POLISHED_CALCITE_BRICKS
		);
		register(BlockProperties.builder().hardness(55.0F).build(), REINFORCED_DEEPSLATE);
	}

	private static void register(BlockProperties properties, Material... materials) {
		for (Material material : materials) {
			if (PROPERTIES.putIfAbsent(material, properties) != null) {
				throw new IllegalStateException("Duplicate simple block " + material);
			}
		}
	}

	static boolean appliesTo(Material material) {
		return PROPERTIES.containsKey(material);
	}

	SimpleBlock(Material material, StateDefinition definition) {
		super(material, PROPERTIES.get(material), definition);
	}

	@Override
	public BlockProperties properties(int protocolVersion) {
		if (protocolVersion < VER_1_8 && material() == Material.GLOWSTONE) {
			return LEGACY_GLOWSTONE;
		}
		if (protocolVersion < VER_1_16 && material() == Material.BEDROCK) {
			return LEGACY_BEDROCK;
		}
		if (protocolVersion < VER_1_15 && material() == Material.END_STONE_BRICKS) {
			return LEGACY_END_STONE_BRICKS;
		}
		return super.properties(protocolVersion);
	}
}

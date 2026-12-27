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
import de.jpx3.intave.block.state.property.Property;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.SlabType;

import java.util.EnumSet;

import static de.jpx3.intave.block.state.property.BlockStateProperties.INVERTED;
import static de.jpx3.intave.block.state.property.BlockStateProperties.LIT;
import static de.jpx3.intave.block.state.property.BlockStateProperties.POWERED;
import static de.jpx3.intave.block.state.property.BlockStateProperties.SLAB_TYPE;
import static de.jpx3.intave.block.type.Material.*;
import static de.jpx3.intave.version.ProtocolVersions.*;

final class LegacyBlockMappings {
	static final int BLOCK_ID_COUNT = 256;
	static final int METADATA_COUNT = 16;

	private final int protocol;
	private final Block[] blocksByMaterial;
	private final BlockState[] statesById = new BlockState[BLOCK_ID_COUNT * METADATA_COUNT];

	private LegacyBlockMappings(int protocol, Block[] blocksByMaterial) {
		this.protocol = protocol;
		this.blocksByMaterial = blocksByMaterial;
	}

	static BlockState[] forProtocol(int protocol, Block[] blocksByMaterial) {
		LegacyBlockMappings mappings = new LegacyBlockMappings(protocol, blocksByMaterial);
		mappings.register();
		return mappings.statesById;
	}

	private Entry id(int blockId) {
		return new Entry(blockId);
	}

	private static Material[] colors(Material white, Material black) {
		EnumSet<Material> colors = EnumSet.range(white, black);
		if (colors.size() != 16) {
			throw new IllegalStateException("Expected 16 colors from " + white + " to " + black);
		}
		return colors.toArray(new Material[0]);
	}

	private void coloredBlocks(int firstId, Material white, Material black, int lastMetadata) {
		Material[] colors = colors(white, black);
		for (int i = 0; i < colors.length; i++) {
			id(firstId + i).range(colors[i], lastMetadata);
		}
	}

	private void register() {
		id(0).block(AIR);
		if (protocol >= VER_1_8) {
			id(1).variants(STONE, GRANITE, POLISHED_GRANITE, DIORITE, POLISHED_DIORITE, ANDESITE, POLISHED_ANDESITE);
		} else {
			id(1).block(STONE);
		}
		id(2).block(GRASS_BLOCK);
		id(3).variants(DIRT, COARSE_DIRT, PODZOL);
		id(4).block(COBBLESTONE);
		id(5).variants(OAK_PLANKS, SPRUCE_PLANKS, BIRCH_PLANKS, JUNGLE_PLANKS, ACACIA_PLANKS, DARK_OAK_PLANKS);
		id(6).repeat(8, OAK_SAPLING, SPRUCE_SAPLING, BIRCH_SAPLING, JUNGLE_SAPLING, ACACIA_SAPLING, DARK_OAK_SAPLING);
		id(7).block(BEDROCK);
		id(8).range(WATER, 15);
		id(9).range(WATER, 15);
		id(10).range(LAVA, 15);
		id(11).range(LAVA, 15);
		id(12).variants(SAND, RED_SAND);
		id(13).block(GRAVEL);
		id(14).block(GOLD_ORE);
		id(15).block(IRON_ORE);

		id(16).block(COAL_ORE);
		id(17).logs(
			new Material[]{OAK_LOG, SPRUCE_LOG, BIRCH_LOG, JUNGLE_LOG},
			new Material[]{OAK_WOOD, SPRUCE_WOOD, BIRCH_WOOD, JUNGLE_WOOD}
		);
		id(18).repeat(4, OAK_LEAVES, SPRUCE_LEAVES, BIRCH_LEAVES, JUNGLE_LEAVES);
		if (protocol >= VER_1_8) {
			id(19).variants(SPONGE, WET_SPONGE);
		} else {
			id(19).block(SPONGE);
		}
		id(20).block(GLASS);
		id(21).block(LAPIS_ORE);
		id(22).block(LAPIS_BLOCK);
		id(23).flagged(DISPENSER);
		id(24).variants(SANDSTONE, CHISELED_SANDSTONE, CUT_SANDSTONE);
		id(25).block(NOTE_BLOCK);
		id(26).values(RED_BED, 0, 1, 2, 3, 8, 9, 10, 11, 12, 13, 14, 15);
		id(27).flagged(POWERED_RAIL);
		id(28).flagged(DETECTOR_RAIL);
		id(29).flagged(STICKY_PISTON);
		id(30).block(COBWEB);
		id(31).variants(DEAD_BUSH, SHORT_GRASS, FERN);

		id(32).block(DEAD_BUSH);
		id(33).flagged(PISTON);
		id(34).flagged(PISTON_HEAD);
		id(35).colorVariants(WHITE_WOOL, BLACK_WOOL);
		id(36).flagged(MOVING_PISTON);
		id(37).block(DANDELION);
		id(38).variants(
			POPPY, BLUE_ORCHID, ALLIUM, AZURE_BLUET, RED_TULIP, ORANGE_TULIP, WHITE_TULIP, PINK_TULIP, OXEYE_DAISY
		);
		id(39).block(BROWN_MUSHROOM);
		id(40).block(RED_MUSHROOM);
		id(41).block(GOLD_BLOCK);
		id(42).block(IRON_BLOCK);
		Material[] stoneSlabs = {
			SMOOTH_STONE_SLAB, SANDSTONE_SLAB, PETRIFIED_OAK_SLAB, COBBLESTONE_SLAB, BRICK_SLAB, STONE_BRICK_SLAB,
			NETHER_BRICK_SLAB, QUARTZ_SLAB
		};
		id(43).variants(stoneSlabs).variantsAt(8,
			SMOOTH_STONE, SMOOTH_SANDSTONE, PETRIFIED_OAK_SLAB, COBBLESTONE_SLAB, BRICK_SLAB, STONE_BRICK_SLAB,
			NETHER_BRICK_SLAB, SMOOTH_QUARTZ
		).with(SLAB_TYPE, SlabType.DOUBLE);
		id(44).repeat(8, stoneSlabs);
		id(45).block(BRICKS);
		id(46).range(TNT, 1);
		id(47).block(BOOKSHELF);

		id(48).block(MOSSY_COBBLESTONE);
		id(49).block(OBSIDIAN);
		id(50).torches(WALL_TORCH, TORCH);
		id(51).range(FIRE, 15);
		id(52).block(SPAWNER);
		id(53).range(OAK_STAIRS, 7);
		id(54).values(CHEST, 2, 3, 4, 5);
		id(55).range(REDSTONE_WIRE, 15);
		id(56).block(DIAMOND_ORE);
		id(57).block(DIAMOND_BLOCK);
		id(58).block(CRAFTING_TABLE);
		id(59).range(WHEAT, 7);
		id(60).range(FARMLAND, 7);
		id(61).values(FURNACE, 2, 3, 4, 5);
		id(62).values(FURNACE, 2, 3, 4, 5).with(LIT, true);
		id(63).range(OAK_SIGN, 15);

		id(64).range(OAK_DOOR, 11);
		id(65).values(LADDER, 2, 3, 4, 5);
		id(66).range(RAIL, 9);
		id(67).range(COBBLESTONE_STAIRS, 7);
		id(68).values(OAK_WALL_SIGN, 2, 3, 4, 5);
		id(69).range(LEVER, 15);
		id(70).range(STONE_PRESSURE_PLATE, 1);
		id(71).range(IRON_DOOR, 11);
		id(72).range(OAK_PRESSURE_PLATE, 1);
		id(73).block(REDSTONE_ORE);
		id(74).block(REDSTONE_ORE).with(LIT, true);
		id(75).torches(REDSTONE_WALL_TORCH, REDSTONE_TORCH).with(LIT, false);
		id(76).torches(REDSTONE_WALL_TORCH, REDSTONE_TORCH);
		id(77).flagged(STONE_BUTTON);
		id(78).range(SNOW, 7);
		id(79).block(ICE);

		id(80).block(SNOW_BLOCK);
		id(81).range(CACTUS, 15);
		id(82).block(CLAY);
		id(83).range(SUGAR_CANE, 15);
		id(84).range(JUKEBOX, 1);
		id(85).block(OAK_FENCE);
		id(86).range(CARVED_PUMPKIN, 3);
		id(87).block(NETHERRACK);
		id(88).block(SOUL_SAND);
		id(89).block(GLOWSTONE);
		id(90).values(NETHER_PORTAL, 1, 2);
		id(91).range(JACK_O_LANTERN, 3);
		id(92).range(CAKE, 6);
		id(93).range(REPEATER, 15);
		id(94).range(REPEATER, 15).with(POWERED, true);
		id(95).colorVariants(WHITE_STAINED_GLASS, BLACK_STAINED_GLASS);

		id(96).range(OAK_TRAPDOOR, 15);
		id(97).variants(
			INFESTED_STONE, INFESTED_COBBLESTONE, INFESTED_STONE_BRICKS, INFESTED_MOSSY_STONE_BRICKS,
			INFESTED_CRACKED_STONE_BRICKS, INFESTED_CHISELED_STONE_BRICKS
		);
		id(98).variants(STONE_BRICKS, MOSSY_STONE_BRICKS, CRACKED_STONE_BRICKS, CHISELED_STONE_BRICKS);
		id(99).mushroom(BROWN_MUSHROOM_BLOCK);
		id(100).mushroom(RED_MUSHROOM_BLOCK);
		id(101).block(IRON_BARS);
		id(102).block(GLASS_PANE);
		id(103).block(MELON);
		id(104).range(PUMPKIN_STEM, 7);
		id(105).range(MELON_STEM, 7);
		id(106).range(VINE, 15);
		id(107).range(OAK_FENCE_GATE, 15);
		id(108).range(BRICK_STAIRS, 7);
		id(109).range(STONE_BRICK_STAIRS, 7);
		id(110).block(MYCELIUM);
		id(111).block(LILY_PAD);

		id(112).block(NETHER_BRICKS);
		id(113).block(NETHER_BRICK_FENCE);
		id(114).range(NETHER_BRICK_STAIRS, 7);
		id(115).range(NETHER_WART, 3);
		id(116).block(ENCHANTING_TABLE);
		id(117).range(BREWING_STAND, 7);
		id(118).block(CAULDRON).values(WATER_CAULDRON, 1, 2, 3);
		id(119).block(END_PORTAL);
		id(120).range(END_PORTAL_FRAME, 7);
		id(121).block(END_STONE);
		id(122).block(DRAGON_EGG);
		id(123).block(REDSTONE_LAMP);
		id(124).block(REDSTONE_LAMP).with(LIT, true);
		Material[] woodSlabs = {OAK_SLAB, SPRUCE_SLAB, BIRCH_SLAB, JUNGLE_SLAB, ACACIA_SLAB, DARK_OAK_SLAB};
		id(125).variants(woodSlabs).with(SLAB_TYPE, SlabType.DOUBLE);
		id(126).repeat(8, woodSlabs);
		id(127).range(COCOA, 11);

		id(128).range(SANDSTONE_STAIRS, 7);
		id(129).block(EMERALD_ORE);
		id(130).values(ENDER_CHEST, 2, 3, 4, 5);
		id(131).range(TRIPWIRE_HOOK, 15);
		id(132).range(TRIPWIRE, protocol >= VER_1_9 ? 14 : 15);
		id(133).block(EMERALD_BLOCK);
		id(134).range(SPRUCE_STAIRS, 7);
		id(135).range(BIRCH_STAIRS, 7);
		id(136).range(JUNGLE_STAIRS, 7);
		if (protocol >= VER_1_9) {
			id(137).flagged(COMMAND_BLOCK);
		} else {
			id(137).range(COMMAND_BLOCK, 1);
		}
		id(138).block(BEACON);
		id(139).variants(COBBLESTONE_WALL, MOSSY_COBBLESTONE_WALL);
		id(140).range(POTTED_CACTUS, 15);
		id(141).range(CARROTS, 7);
		id(142).range(POTATOES, 7);
		id(143).flagged(OAK_BUTTON);

		id(144).flagged(SKULL);
		id(145).values(ANVIL, 0, 1, 2, 3)
			.values(CHIPPED_ANVIL, 4, 5, 6, 7)
			.values(DAMAGED_ANVIL, 8, 9, 10, 11);
		id(146).values(TRAPPED_CHEST, 2, 3, 4, 5);
		id(147).range(LIGHT_WEIGHTED_PRESSURE_PLATE, 15);
		id(148).range(HEAVY_WEIGHTED_PRESSURE_PLATE, 15);
		id(149).range(COMPARATOR, 15);
		id(150).range(COMPARATOR, 15);
		id(151).range(DAYLIGHT_DETECTOR, 15);
		id(152).block(REDSTONE_BLOCK);
		id(153).block(NETHER_QUARTZ_ORE);
		id(154).values(HOPPER, 0, 2, 3, 4, 5, 8, 10, 11, 12, 13);
		id(155).variants(QUARTZ_BLOCK, CHISELED_QUARTZ_BLOCK).values(QUARTZ_PILLAR, 2, 3, 4);
		id(156).range(QUARTZ_STAIRS, 7);
		id(157).flagged(ACTIVATOR_RAIL);
		id(158).flagged(DROPPER);
		id(159).colorVariants(WHITE_TERRACOTTA, BLACK_TERRACOTTA);

		id(160).colorVariants(WHITE_STAINED_GLASS_PANE, BLACK_STAINED_GLASS_PANE);
		id(161).repeat(4, ACACIA_LEAVES, DARK_OAK_LEAVES);
		id(162).logs(new Material[]{ACACIA_LOG, DARK_OAK_LOG}, new Material[]{ACACIA_WOOD, DARK_OAK_WOOD});
		id(163).range(ACACIA_STAIRS, 7);
		id(164).range(DARK_OAK_STAIRS, 7);

		if (protocol >= VER_1_8) {
			id(165).block(SLIME_BLOCK);
			id(166).block(BARRIER);
			id(167).range(IRON_TRAPDOOR, 15);
			id(168).variants(PRISMARINE, PRISMARINE_BRICKS, DARK_PRISMARINE);
			id(169).block(SEA_LANTERN);
		}

		id(170).values(HAY_BLOCK, 0, 4, 8);
		id(171).colorVariants(WHITE_CARPET, BLACK_CARPET);
		id(172).block(TERRACOTTA);
		id(173).block(COAL_BLOCK);
		id(174).block(PACKED_ICE);
		id(175).variants(SUNFLOWER, LILAC, TALL_GRASS, LARGE_FERN, ROSE_BUSH, PEONY).values(PEONY, 8, 9, 10, 11);

		if (protocol >= VER_1_8) {
			id(176).range(WHITE_BANNER, 15);
			id(177).values(WHITE_WALL_BANNER, 2, 3, 4, 5);
			id(178).range(DAYLIGHT_DETECTOR, 15).with(INVERTED, true);
			id(179).variants(RED_SANDSTONE, CHISELED_RED_SANDSTONE, CUT_RED_SANDSTONE);
			id(180).range(RED_SANDSTONE_STAIRS, 7);
			id(181).block(RED_SANDSTONE_SLAB).values(SMOOTH_RED_SANDSTONE, 8).with(SLAB_TYPE, SlabType.DOUBLE);
			id(182).values(RED_SANDSTONE_SLAB, 0, 8);
			id(183).range(SPRUCE_FENCE_GATE, 15);
			id(184).range(BIRCH_FENCE_GATE, 15);
			id(185).range(JUNGLE_FENCE_GATE, 15);
			id(186).range(DARK_OAK_FENCE_GATE, 15);
			id(187).range(ACACIA_FENCE_GATE, 15);
			id(188).block(SPRUCE_FENCE);
			id(189).block(BIRCH_FENCE);
			id(190).block(JUNGLE_FENCE);
			id(191).block(DARK_OAK_FENCE);
			id(192).block(ACACIA_FENCE);
			id(193).range(SPRUCE_DOOR, 11);
			id(194).range(BIRCH_DOOR, 11);
			id(195).range(JUNGLE_DOOR, 11);
			id(196).range(ACACIA_DOOR, 11);
			id(197).range(DARK_OAK_DOOR, 11);
		}

		if (protocol >= VER_1_9) {
			id(198).range(END_ROD, 5);
			id(199).block(CHORUS_PLANT);
			id(200).range(CHORUS_FLOWER, 5);
			id(201).block(PURPUR_BLOCK);
			id(202).values(PURPUR_PILLAR, 0, 4, 8);
			id(203).range(PURPUR_STAIRS, 7);
			id(204).block(PURPUR_SLAB).with(SLAB_TYPE, SlabType.DOUBLE);
			id(205).values(PURPUR_SLAB, 0, 8);
			id(206).block(END_STONE_BRICKS);
			id(207).range(BEETROOTS, 3);
			id(208).block(DIRT_PATH);
			id(209).block(END_GATEWAY);
			id(210).flagged(REPEATING_COMMAND_BLOCK);
			id(211).flagged(CHAIN_COMMAND_BLOCK);
			id(212).range(FROSTED_ICE, 3);
		}

		if (protocol >= VER_1_10) {
			id(213).block(MAGMA_BLOCK);
			id(214).block(NETHER_WART_BLOCK);
			id(215).block(RED_NETHER_BRICKS);
			id(216).values(BONE_BLOCK, 0, 4, 8);
			id(217).block(STRUCTURE_VOID);
		}

		if (protocol >= VER_1_11) {
			id(218).flagged(OBSERVER);
			coloredBlocks(219, WHITE_SHULKER_BOX, BLACK_SHULKER_BOX, 5);
		}

		if (protocol >= VER_1_12) {
			coloredBlocks(235, WHITE_GLAZED_TERRACOTTA, BLACK_GLAZED_TERRACOTTA, 3);
			id(251).colorVariants(WHITE_CONCRETE, BLACK_CONCRETE);
			id(252).colorVariants(WHITE_CONCRETE_POWDER, BLACK_CONCRETE_POWDER);
		}

		if (protocol >= VER_1_9) {
			id(255).range(STRUCTURE_BLOCK, 3);
		}
	}

	private final class Entry {
		private final int blockId;
		private final int firstStateId;

		private Entry(int blockId) {
			this.blockId = blockId;
			this.firstStateId = blockId * METADATA_COUNT;
		}

		private void add(int metadata, Material material) {
			if (metadata < 0 || metadata >= METADATA_COUNT) {
				throw new IllegalArgumentException("Invalid legacy metadata " + metadata + " for block ID " + blockId);
			}
			int stateId = firstStateId + metadata;
			if (statesById[stateId] != null) {
				throw new IllegalStateException("Duplicate legacy state " + blockId + ":" + metadata + " in protocol " + protocol);
			}
			Block block = blocksByMaterial[material.ordinal()];
			if (block == null) {
				block = Blocks.resolve(material, protocol);
				blocksByMaterial[material.ordinal()] = block;
			}
			statesById[stateId] = block.getStateFromMeta(metadata);
		}

		private Entry block(Material material) {
			add(0, material);
			return this;
		}

		private Entry values(Material material, int... metadata) {
			for (int value : metadata) {
				add(value, material);
			}
			return this;
		}

		private Entry range(Material material, int last) {
			for (int metadata = 0; metadata <= last; metadata++) {
				add(metadata, material);
			}
			return this;
		}

		private void flagged(Material material) {
			values(material, 0, 1, 2, 3, 4, 5, 8, 9, 10, 11, 12, 13);
		}

		private Entry variants(Material... materials) {
			return variantsAt(0, materials);
		}

		private Entry variantsAt(int start, Material... materials) {
			for (int i = 0; i < materials.length; i++) {
				add(start + i, materials[i]);
			}
			return this;
		}

		private void colorVariants(Material white, Material black) {
			variants(colors(white, black));
		}

		private void repeat(int stride, Material... materials) {
			for (int offset = 0; offset < METADATA_COUNT; offset += stride) {
				variantsAt(offset, materials);
			}
		}

		private void logs(Material[] logs, Material[] wood) {
			variantsAt(0, logs);
			variantsAt(4, logs);
			variantsAt(8, logs);
			variantsAt(12, wood);
		}

		private Entry torches(Material wall, Material floor) {
			return variantsAt(1, wall, wall, wall, wall, floor);
		}

		private void mushroom(Material cap) {
			range(cap, 9);
			add(10, MUSHROOM_STEM);
			add(14, cap);
			add(15, MUSHROOM_STEM);
		}

		// Some block IDs encode properties independently of the metadata.
		private <T extends Comparable<T>> void with(Property<T> property, T value) {
			for (int id = firstStateId; id < firstStateId + METADATA_COUNT; id++) {
				BlockState state = statesById[id];
				if (state != null && state.properties().containsKey(property)) {
					statesById[id] = state.withProperty(property, value);
				}
			}
		}
	}
}

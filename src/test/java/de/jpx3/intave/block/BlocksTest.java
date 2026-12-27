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
import org.junit.jupiter.api.Test;

import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class BlocksTest {
	@Test
	void globalStateLookupDoesNotWaitForRegistrationLock() throws Exception {
		var state = Blocks.get(Material.HOPPER).defaultBlockState();
		int id = state.globalId();
		try (var reader = Executors.newSingleThreadExecutor()) {
			synchronized (Blocks.class) {
				var lookup = reader.submit(() -> Blocks.stateByGlobalId(id));
				assertSame(state, lookup.get(5, TimeUnit.SECONDS));
			}
		}
	}

	@Test
	void airHasGlobalIdZeroAcrossProtocols() {
		assertEquals(0, Blocks.AIR.defaultBlockState().globalId());
		assertSame(Blocks.AIR.defaultBlockState(), Blocks.stateByGlobalId(0));
		for (int protocol : Blocks.supportedProtocolVersions()) {
			assertSame(Blocks.AIR, Blocks.forProtocol(protocol).get(Material.AIR));
		}
	}

	@Test
	void allLookupsUseTheLatestRegistry() {
		assertRegistered(Material.AIR, AirBlock.class);
		assertRegistered(Material.STONE, SimpleBlock.class);
		assertRegistered(Material.GRANITE, SimpleBlock.class);
		assertRegistered(Material.HOPPER, HopperBlock.class);
		assertRegistered(Material.SLIME_BLOCK, SlimeBlock.class);
		assertRegistered(Material.BAMBOO, BambooBlock.class);
		assertRegistered(Material.BAMBOO_BLOCK, RotatedPillarBlock.class);
	}

	private static void assertRegistered(Material material, Class<? extends Block> type) {
		Block block = assertInstanceOf(type, Blocks.forProtocol(Blocks.LATEST_PROTOCOL).get(material));
		assertSame(block, Blocks.get(material.name()));
		assertSame(block, Blocks.get(material));
		assertSame(block, Blocks.get(org.bukkit.Material.valueOf(material.name())));
	}

	@Test
	void similarMaterialNamesSelectTheCorrectFamily() {
		assertSame(SlabBlock.class, Blocks.get(Material.WAXED_WEATHERED_CUT_COPPER_SLAB).getClass());
		assertSame(WeatheringCopperSlabBlock.class, Blocks.get(Material.WEATHERED_CUT_COPPER_SLAB).getClass());
		assertSame(StandingSignBlock.class, Blocks.get(Material.OAK_SIGN).getClass());
		assertSame(WallSignBlock.class, Blocks.get(Material.OAK_WALL_SIGN).getClass());
		assertSame(CeilingHangingSignBlock.class, Blocks.get(Material.OAK_HANGING_SIGN).getClass());
		assertSame(WallHangingSignBlock.class, Blocks.get(Material.OAK_WALL_HANGING_SIGN).getClass());
		assertSame(SaplingBlock.class, Blocks.get(Material.OAK_SAPLING).getClass());
		assertSame(BambooSaplingBlock.class, Blocks.get(Material.BAMBOO_SAPLING).getClass());
		assertSame(FlowerPotBlock.class, Blocks.get(Material.POTTED_OAK_SAPLING).getClass());
	}

	@Test
	void physicalPropertiesCanVaryWithinAFamily() {
		int protocol = Blocks.LATEST_PROTOCOL;
		assertSame(BlockProperties.DEFAULT, new UnregisteredBlock(Material.STONE).properties(protocol));
		assertEquals(1.5F, Blocks.get(Material.STONE).properties(protocol).hardness());
		BlockProperties granite = Blocks.get(Material.GRANITE).properties(protocol);
		assertEquals(1.5F, granite.hardness());
		assertTrue(granite.requiresCorrectTool());
		assertEquals(-1.0F, Blocks.get(Material.BEDROCK).properties(protocol).hardness());
		assertEquals(2.0F, Blocks.get(Material.BAMBOO_BLOCK).properties(protocol).hardness());
		BlockProperties log = Blocks.get(Material.OAK_LOG).properties(protocol);
		assertEquals(2.0F, log.hardness());
		assertFalse(log.requiresCorrectTool());
		BlockProperties sapling = Blocks.get(Material.MANGROVE_PROPAGULE).properties(protocol);
		assertFalse(sapling.hasCollision());
		assertSame(BlockProperties.OffsetType.XZ, sapling.offsetType());
		assertSame(BlockProperties.OffsetType.NONE, Blocks.get(Material.OAK_SAPLING).properties(protocol).offsetType());
	}

	@Test
	void unknownNamesAndItemsHaveNoBlock() {
		assertNull(Blocks.get("NOT_A_BLOCK"));
		assertNull(Blocks.get("stone"));
		assertNull(Blocks.get("minecraft:stone"));
		assertNull(Blocks.get(org.bukkit.Material.DIAMOND_SWORD));
	}

	@Test
	void nullInputsHaveNoBlock() {
		assertNull(Blocks.get((String) null));
		assertNull(Blocks.get((Material) null));
		assertNull(Blocks.get((org.bukkit.Material) null));
	}
}

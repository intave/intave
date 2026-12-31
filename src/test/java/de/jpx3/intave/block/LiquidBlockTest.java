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

import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static de.jpx3.intave.block.state.property.BlockStateProperties.LEVEL;
import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;
import static de.jpx3.intave.block.type.Material.*;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;
import static org.junit.jupiter.api.Assertions.*;

final class LiquidBlockTest {
	@Test
	void legacyRaysOnlyHitLiquidSourcesWhenRequested() {
		BlockRegistry registry = Blocks.forProtocol(VER_1_8);
		for (Material material : new Material[]{WATER, LAVA}) {
			Block block = registry.get(material);
			for (BlockState state : block.states()) {
				assertFalse(block.canCollideCheck(state, false), state::toString);
				assertEquals(state.fluid().isSource(), block.canCollideCheck(state, true), state::toString);
			}
		}
	}

	@Test
	void sourceFlowingAndFallingLevelsMatchProtocol754() {
		BlockRegistry registry = Blocks.forProtocol(754);
		int[] amounts = {8, 7, 6, 5, 4, 3, 2, 1, 8, 8, 8, 8, 8, 8, 8, 8};
		for (int level = 0; level < amounts.length; level++) {
			checkLiquid(registry.stateById(34 + level), WATER, level, amounts[level]);
			checkLiquid(registry.stateById(50 + level), LAVA, level, amounts[level]);
		}
	}

	private void checkLiquid(BlockState state, Material material, int level, int amount) {
		Fluid fluid = state.fluid();
		assertSame(material, state.material());
		assertEquals(level, state.property(LEVEL));
		assertSame(fluid, state.fluid());
		assertFalse(fluid.isDry());
		assertEquals(material == WATER, fluid.isOfWater());
		assertEquals(material == LAVA, fluid.isOfLava());
		assertEquals(level, fluid.level());
		assertEquals(level == 0, fluid.isSource());
		assertEquals(level >= 8, fluid.falling());
		assertEquals(amount / 9.0F, fluid.height());
	}

	@Test
	void legacyFlowingAndStationaryIdsShareTheSameFluids() {
		BlockRegistry modern = Blocks.forProtocol(754);
		for (int protocol : new int[]{5, 47, 340}) {
			BlockRegistry legacy = Blocks.forProtocol(protocol);
			for (int blockId = 8; blockId <= 11; blockId++) {
				BlockState source = modern.get(blockId < 10 ? WATER : LAVA).defaultBlockState();
				for (int level = 0; level < 16; level++) {
					BlockState state = legacy.stateById((blockId << 4) | level);
					assertSame(source.withProperty(LEVEL, level).fluid(), state.fluid());
				}
			}
		}
	}

	@Test
	void everyWaterloggedStateUsesSourceWaterOnlyWhenWet() {
		Fluid water = Blocks.forProtocol(754).get(WATER).defaultBlockState().fluid();
		Set<Block> checked = new HashSet<>();
		for (int protocol : Blocks.supportedProtocolVersions()) {
			BlockRegistry registry = Blocks.forProtocol(protocol);
			for (Material material : Material.values()) {
				Block block = registry.get(material);
				if (block == null || !checked.add(block) || block.defaultBlockState().property(WATERLOGGED) == null) {
					continue;
				}
				for (BlockState state : block.states()) {
					assertSame(state.property(WATERLOGGED) ? water : Fluid.dry(), state.fluid(), state::toString);
				}
			}
		}
	}

	@Test
	void underwaterPlantsAndBubbleColumnsHoldSourceWaterWithoutWaterlogged() {
		BlockRegistry aquatic = Blocks.forProtocol(393);
		Fluid water = aquatic.get(WATER).defaultBlockState().fluid();
		for (Material material : new Material[]{KELP, KELP_PLANT, SEAGRASS, TALL_SEAGRASS, BUBBLE_COLUMN, CONDUIT, TUBE_CORAL}) {
			for (BlockState state : aquatic.get(material).states()) {
				assertNull(state.property(WATERLOGGED));
				assertSame(water, state.fluid(), state::toString);
			}
		}
		BlockRegistry latest = Blocks.forProtocol(Blocks.LATEST_PROTOCOL);
		for (Material material : new Material[]{WATER_CAULDRON, LAVA_CAULDRON, WET_SPONGE, ICE}) {
			assertTrue(latest.get(material).defaultBlockState().fluid().isDry(), material::name);
		}
	}
}

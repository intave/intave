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

package de.jpx3.intave.block.state;

import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.RailShape;
import de.jpx3.intave.share.RedstoneSide;
import org.junit.jupiter.api.Test;

import java.util.stream.Collectors;

import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static org.junit.jupiter.api.Assertions.*;

final class BlockStatesTest {
	@Test
	void protocolsWithTheSameRegistrationOrderAndDefinitionsShareTheirRegistry() {
		assertEquals(BlockStateTables.INDEX.keySet().stream().map(Integer::parseInt).collect(Collectors.toSet()),
			Blocks.supportedProtocolVersions());
		assertNotSame(Blocks.forProtocol(393), Blocks.forProtocol(401));
		assertSame(Blocks.forProtocol(401), Blocks.forProtocol(404));
		BlockStateTables.INDEX.forEach((id, table) -> {
			int protocol = Integer.parseInt(id);
			assertTrue(table <= protocol, id);
			assertEquals(table, BlockStateTables.INDEX.get(table.toString()), id);
			assertSame(Blocks.forProtocol(table), Blocks.forProtocol(protocol), id);
		});
	}

	@Test
	void protocolFiveOnlyAcceptsBlockStatesPresentInTheLegacyClient() {
		for (int id : new int[]{17, 305, 165 << 4, 166 << 4, 168 << 4, 176 << 4}) {
			assertThrows(IllegalArgumentException.class, () -> Blocks.forProtocol(5).stateById(id));
		}
		assertSame(Material.BLACK_CARPET, Blocks.forProtocol(5).stateById((171 << 4) | 15).material());
	}

	@Test
	void returnsNativePropertiesWithoutProjectingOntoAnotherVersion() {
		BlockState fence = Blocks.forProtocol(774).stateById(6787);
		assertSame(Material.OAK_FENCE, fence.material());
		assertEquals("OAK_FENCE[east=false,north=true,south=false,waterlogged=false,west=false]", fence.toString());
		assertEquals(true, fence.property(NORTH));
		assertNull(fence.property(NORTH_WALL));
		assertNull(fence.property(NORTH_REDSTONE));

		BlockRegistry registry = Blocks.forProtocol(404);
		BlockState cauldron = registry.stateById(4624);
		assertSame(Material.WATER_CAULDRON, cauldron.material());
		assertEquals(2, cauldron.property(LEVEL_CAULDRON_WITH_EMPTY));
		assertNull(cauldron.property(LEVEL_CAULDRON));
		assertEquals(0, registry.stateById(4622).property(LEVEL_CAULDRON_WITH_EMPTY));
		assertSame(Material.CAULDRON, registry.stateById(4622).material());
		assertSame(Material.SMOOTH_STONE_SLAB, registry.stateById(7297).material());
		assertSame(Material.STONE_SLAB, Blocks.forProtocol(477).stateById(7803).material());
	}

	@Test
	void legacyStatesKeepThePropertyOfTheirBlockEvenWhenTheValueIsAmbiguous() {
		BlockRegistry registry = Blocks.forProtocol(47);
		BlockState piston = registry.stateById(530);
		assertSame(Direction.NORTH, piston.property(FACING));
		assertNull(piston.property(HORIZONTAL_FACING));
		assertNull(piston.property(FACING_HOPPER));
		assertSame(Direction.NORTH, registry.stateById(866).property(HORIZONTAL_FACING));
		assertSame(Direction.NORTH, registry.stateById(2466).property(FACING_HOPPER));
		assertSame(RedstoneSide.NONE, registry.stateById(880).property(NORTH_REDSTONE));
		assertSame(RailShape.NORTH_SOUTH, registry.stateById(432).property(RAIL_SHAPE_STRAIGHT));
		assertSame(RailShape.NORTH_SOUTH, registry.stateById(1056).property(RAIL_SHAPE));
		assertEquals(0, registry.stateById(944).property(AGE_7));
		assertEquals(0, registry.stateById(1296).property(AGE_15));
		assertEquals(1, registry.stateById(1889).property(LEVEL_CAULDRON_WITH_EMPTY));
		assertEquals("OAK_STAIRS[facing=east,half=bottom,shape=straight]", registry.stateById(848).toString());
		assertThrows(UnsupportedOperationException.class, () -> piston.properties().clear());
	}
}

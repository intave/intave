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
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.DoorHingeSide;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static org.junit.jupiter.api.Assertions.*;

final class BlockRegistryTest {
	@Test
	void oneHopperHasOneGlobalIdentityAndDifferentWireIds() {
		BlockRegistry first = Blocks.forProtocol(758);
		BlockRegistry second = Blocks.forProtocol(759);
		Block hopper = first.get(Material.HOPPER);
		BlockState state = hopper.defaultBlockState();
		assertSame(hopper, second.get("HOPPER"));
		assertSame(hopper, first.get(org.bukkit.Material.HOPPER));
		assertSame(hopper, first.blockById(first.blockId(Material.HOPPER)));
		assertSame(state, first.stateById(6934));
		assertSame(state, second.stateById(7345));
		assertSame(state, Blocks.stateByGlobalId(state.globalId()));
		assertEquals(6934, first.stateId(state));
		assertEquals(7345, second.stateId(state));
		assertSame(Blocks.forProtocol(401), Blocks.forProtocol(404));
		assertNull(Blocks.forProtocol(401).get(Material.BAMBOO));
		assertSame(Blocks.get(Material.BAMBOO), second.get(Material.BAMBOO));
		assertSame(Blocks.get(Material.BAMBOO_BLOCK), Blocks.forProtocol(778).get(Material.BAMBOO_BLOCK));
		assertSame(Blocks.get(Material.SLIME_BLOCK), first.get(Material.SLIME_BLOCK));
		assertSame(Blocks.get(Material.STONE), first.get(Material.STONE));
	}

	@Test
	void differentDefinitionsKeepTheirOwnPropertiesAndIds() {
		BlockRegistry earlier = Blocks.forProtocol(758);
		BlockRegistry later = Blocks.forProtocol(759);
		Block dry = earlier.get(Material.OAK_LEAVES);
		Block wet = later.get(Material.OAK_LEAVES);
		assertNotSame(dry, wet);
		assertSame(dry, Blocks.forProtocol(393).get(Material.OAK_LEAVES));
		assertSame(wet, Blocks.forProtocol(778).get(Material.OAK_LEAVES));
		assertSame(Blocks.forProtocol(Blocks.LATEST_PROTOCOL).get(Material.OAK_LEAVES), Blocks.get(Material.OAK_LEAVES));
		assertEquals(14, dry.states().size());
		assertEquals(28, wet.states().size());
		assertNull(dry.defaultBlockState().property(WATERLOGGED));
		assertEquals(false, wet.defaultBlockState().property(WATERLOGGED));
		assertNotEquals(dry.defaultBlockState().globalId(), wet.defaultBlockState().globalId());
		assertThrows(IllegalArgumentException.class, () -> earlier.stateId(wet.defaultBlockState()));

		Block wall = Blocks.forProtocol(573).get(Material.COBBLESTONE_WALL);
		Block modern = Blocks.forProtocol(735).get(Material.COBBLESTONE_WALL);
		assertEquals(64, wall.states().size());
		assertEquals(324, modern.states().size());
		assertEquals(false, wall.defaultBlockState().property(EAST));
		assertNull(modern.defaultBlockState().property(EAST));
		assertNotNull(modern.defaultBlockState().property(EAST_WALL));
	}

	@Test
	void metadataGapsAndUnencodablePropertyCombinationsAreRejected() {
		BlockRegistry registry = Blocks.forProtocol(47);
		assertSame(registry.get(Material.HOPPER).defaultBlockState(), registry.stateById(2464));
		assertThrows(IllegalArgumentException.class, () -> registry.stateById(2465));
		assertThrows(IllegalArgumentException.class, () -> registry.withProperty(2465, FACING_HOPPER, Direction.NORTH));
		assertEquals(2466, registry.withProperty(2464, FACING_HOPPER, Direction.NORTH));
		BlockState connectedWall = registry.stateById(2224).withProperty(UP, true);
		assertThrows(IllegalArgumentException.class, () -> registry.stateId(connectedWall));
		assertThrows(IllegalArgumentException.class, () -> registry.withProperty(2224, UP, true));
		assertThrows(IllegalArgumentException.class, () -> registry.stateById(-1));
		assertThrows(IllegalArgumentException.class, () -> registry.stateById(4096));
		assertThrows(IllegalArgumentException.class, () -> Blocks.forProtocol(-1));
		assertThrows(IllegalArgumentException.class, () -> Blocks.stateByGlobalId(-1));
	}

	@Test
	void onlyWireEditsPreserveTheOriginalLegacyLiquidId() {
		for (int protocol : new int[]{5, 47, 340}) {
			BlockRegistry registry = Blocks.forProtocol(protocol);
			for (int flowing : new int[]{128, 160}) {
				int stationary = flowing + 16;
				BlockState source = registry.stateById(stationary);
				assertSame(registry.stateById(flowing), source);
				assertSame(source, Blocks.stateByGlobalId(source.globalId()));
				assertEquals(flowing, registry.stateId(source));
				for (int level = 0; level < 16; level++) {
					BlockState changed = source.withProperty(LEVEL, level);
					assertSame(changed, registry.stateById(flowing + level));
					assertSame(changed, registry.stateById(stationary + level));
					assertEquals(flowing + level, registry.stateId(changed));
					assertEquals(flowing + level, registry.withProperty(flowing, LEVEL, level));
					assertEquals(stationary + level, registry.withProperty(stationary, LEVEL, level));
					assertEquals(stationary, registry.withProperty(stationary + level, LEVEL, 0));
				}
			}
		}
	}

	@Test
	void flattenedWireEditsUseTheTargetProtocolsStateOrder() {
		for (int protocol : new int[]{393, 754, 759, Blocks.LATEST_PROTOCOL}) {
			BlockRegistry registry = Blocks.forProtocol(protocol);
			int id = registry.defaultStateId(Material.HOPPER);
			BlockState north = registry.stateById(id).withProperty(FACING_HOPPER, Direction.NORTH);
			assertEquals(registry.stateId(north), registry.withProperty(id, FACING_HOPPER, Direction.NORTH));
			assertEquals(id, registry.withProperty(id, FACING_HOPPER, Direction.DOWN));
		}
	}

	@Test
	void metadataDoesNotChangeTheStateDefinitionOrItsDefault() {
		BlockRegistry legacy = Blocks.forProtocol(5);
		BlockRegistry flattened = Blocks.forProtocol(393);
		Block frame = legacy.get(Material.END_PORTAL_FRAME);
		assertSame(frame, flattened.get(Material.END_PORTAL_FRAME));
		assertSame(frame.defaultBlockState(), legacy.stateById(1922));
		assertEquals(1922, legacy.defaultStateId(Material.END_PORTAL_FRAME));
		assertSame(Direction.NORTH, frame.defaultBlockState().property(HORIZONTAL_FACING));
		assertEquals(false, frame.defaultBlockState().property(EYE));
		for (int metadata = 0; metadata < 8; metadata++) {
			BlockState state = frame.getStateFromMeta(metadata);
			assertSame(state, legacy.stateById(1920 + metadata));
			assertSame(state, flattened.stateById(flattened.stateId(state)));
			assertEquals(metadata >= 4, state.property(EYE));
		}
	}

	@Test
	void legacyBlockIdsSupplyPropertiesIndependentOfMetadata() {
		BlockRegistry registry = Blocks.forProtocol(5);
		BlockState furnace = registry.stateById(61 << 4 | 2);
		BlockState lit = registry.stateById(62 << 4 | 2);
		assertSame(Direction.NORTH, furnace.property(HORIZONTAL_FACING));
		assertEquals(false, furnace.property(LIT));
		assertSame(lit, furnace.withProperty(LIT, true));
		assertSame(registry.stateById(94 << 4 | 11), registry.stateById(93 << 4 | 11).withProperty(POWERED, true));
		assertEquals(128, Blocks.forProtocol(47).stateId(registry.stateById(144)));
	}

	@Test
	void metadataLeavesNeighborPropertiesAtTheirDefaults() {
		for (int protocol : new int[]{5, 47, 107, 335}) {
			BlockRegistry registry = Blocks.forProtocol(protocol);
			BlockState lower = registry.stateById(1028);
			assertSame(Direction.EAST, lower.property(HORIZONTAL_FACING));
			assertEquals(true, lower.property(OPEN));
			assertSame(DoorHingeSide.LEFT, lower.property(DOOR_HINGE));
			BlockState upper = registry.stateById(1035);
			assertSame(Direction.NORTH, upper.property(HORIZONTAL_FACING));
			assertSame(DoorHingeSide.RIGHT, upper.property(DOOR_HINGE));
			assertEquals(true, upper.property(POWERED));
			assertEquals(false, registry.stateById(1696).property(UP));
		}
	}

	@Test
	void legacyFlagsFollowTheClientVersion() {
		for (int protocol : new int[]{5, 47}) {
			BlockRegistry registry = Blocks.forProtocol(protocol);
			assertEquals(false, registry.stateById(2192).property(TRIGGERED));
			assertEquals(true, registry.stateById(2193).property(TRIGGERED));
			assertNull(registry.stateById(2193).property(FACING));
			BlockState wire = registry.stateById(2112);
			assertEquals(false, wire.property(SUSPENDED));
			assertSame(registry.stateById(2114), wire.withProperty(SUSPENDED, true));
		}
		BlockRegistry later = Blocks.forProtocol(107);
		assertNull(later.stateById(2192).property(TRIGGERED));
		assertSame(Direction.UP, later.stateById(2193).property(FACING));
		assertNull(later.stateById(2114).property(SUSPENDED));
		assertSame(later.stateById(2112), later.stateById(2114));
		assertEquals(2112, later.stateId(later.stateById(2114)));
		assertSame(later.stateById(2115), later.stateById(2114).withProperty(POWERED, true));
		assertEquals(2114, later.withProperty(2114, POWERED, false));
		assertEquals(2115, later.withProperty(2114, POWERED, true));
		// Slot 15 doesn't exist in this registry. Fall back to the canonical metadata 13.
		assertEquals(2125, later.withProperty(2126, POWERED, true));
	}

	@Test
	void oneFamilyOwnsItsVersionChangesIncludingDefaults() {
		BlockRegistry earlier = Blocks.forProtocol(774);
		BlockRegistry later = Blocks.forProtocol(775);
		Block oldSign = earlier.get(Material.OAK_SIGN);
		Block newSign = later.get(Material.OAK_SIGN);
		assertInstanceOf(StandingSignBlock.class, oldSign);
		assertInstanceOf(StandingSignBlock.class, newSign);
		assertNotSame(oldSign, newSign);
		assertEquals(0, oldSign.defaultBlockState().property(ROTATION_16));
		assertEquals(8, newSign.defaultBlockState().property(ROTATION_16));
		assertSame(oldSign, Blocks.forProtocol(393).get(Material.OAK_SIGN));
		assertSame(newSign, Blocks.get(Material.OAK_SIGN));
		assertSame(earlier.get(Material.OAK_WALL_SIGN), later.get(Material.OAK_WALL_SIGN));
		for (int protocol : Blocks.supportedProtocolVersions()) {
			BlockRegistry registry = Blocks.forProtocol(protocol);
			assertInstanceOf(WallBlock.class, registry.get(Material.COBBLESTONE_WALL));
			assertInstanceOf(LeavesBlock.class, registry.get(Material.OAK_LEAVES));
			assertInstanceOf(StairBlock.class, registry.get(Material.OAK_STAIRS));
			assertInstanceOf(SlabBlock.class, registry.get(Material.OAK_SLAB));
			assertInstanceOf(DoorBlock.class, registry.get(Material.OAK_DOOR));
			assertSame(Blocks.get(Material.HOPPER), registry.get(Material.HOPPER));
		}
	}
}

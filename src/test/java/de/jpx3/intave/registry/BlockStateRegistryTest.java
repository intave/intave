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

package de.jpx3.intave.registry;

import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.packet.wire.WirePacketTestSupport;
import de.jpx3.intave.share.Axis;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Half;
import de.jpx3.intave.share.StairsShape;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static de.jpx3.intave.packet.PacketDirection.CLIENTBOUND;
import static org.junit.jupiter.api.Assertions.*;

final class BlockStateRegistryTest {
	@Test
	void coversEverySupportedWireProtocolAndRejectsUnknownProtocols() {
		for (int protocol : WirePacketTestSupport.registry(CLIENTBOUND).supportedProtocolVersions()) {
			assertTrue(Blocks.supportedProtocolVersions().contains(protocol), "Protocol " + protocol);
			assertSame(Material.AIR, Blocks.forProtocol(protocol).stateById(0).material());
		}
		assertThrows(IllegalArgumentException.class, () -> Blocks.forProtocol(9999).stateById(0));
		assertThrows(IllegalArgumentException.class, () -> Blocks.forProtocol(769).stateById(-1));
		assertThrows(IllegalArgumentException.class, () -> Blocks.forProtocol(769).stateById(27866));
		assertThrows(IllegalArgumentException.class, () -> Blocks.forProtocol(47).stateById(4096));
		assertThrows(UnsupportedOperationException.class, () -> Blocks.supportedProtocolVersions().clear());
	}

	@Test
	void usesActualStateOrderingAcrossFlatteningAndRegistryChanges() {
		int[] protocols = {393, 404, 735, 754, 765, 769, 777};
		int[] stairs = {1719, 1720, 2025, 2025, 2945, 3000, 5534};
		int[] logs = {72, 72, 73, 73, 130, 136, 139};
		for (int i = 0; i < protocols.length; i++) {
			BlockRegistry registry = Blocks.forProtocol(protocols[i]);
			BlockState state = registry.stateById(stairs[i]);
			assertSame(Material.OAK_STAIRS, state.material());
			assertEquals(4, state.properties().size());
			assertSame(Direction.EAST, state.property(HORIZONTAL_FACING));
			assertSame(Half.BOTTOM, state.property(HALF));
			assertSame(StairsShape.STRAIGHT, state.property(STAIRS_SHAPE));
			assertEquals(false, state.property(WATERLOGGED));

			assertSame(Material.OAK_LOG, registry.stateById(logs[i]).material());
			assertSame(Axis.X_AXIS, registry.stateById(logs[i]).property(AXIS));
		}
	}

	@Test
	void resolvesRangeBoundariesWithoutLeakingIntoAdjacentBlocks() {
		BlockRegistry registry = Blocks.forProtocol(769);
		assertSame(Material.AIR, registry.stateById(0).material());
		assertSame(Material.STONE, registry.stateById(1).material());
		assertEquals("OAK_LOG[axis=x]", registry.stateById(136).toString());
		assertEquals("OAK_LOG[axis=z]", registry.stateById(138).toString());
		assertEquals("SPRUCE_LOG[axis=x]", registry.stateById(139).toString());
		assertEquals("OAK_STAIRS[facing=north,half=top,shape=straight,waterlogged=true]",
			registry.stateById(2929).toString());
		assertEquals("OAK_STAIRS[facing=east,half=bottom,shape=outer_right,waterlogged=false]",
			registry.stateById(3008).toString());
		assertSame(Material.POTTED_CLOSED_EYEBLOSSOM, registry.stateById(27865).material());
		assertThrows(IllegalArgumentException.class, () -> registry.stateById(Integer.MAX_VALUE));
	}

	@Test
	void legacyMetadataStaysInItsOwnRegistry() {
		assertSame(Material.GRANITE, Blocks.forProtocol(47).stateById(17).material());
		assertSame(Material.LIME_WOOL, Blocks.forProtocol(340).stateById((35 << 4) | 5).material());
		assertEquals(0, Blocks.forProtocol(340).legacyVariantId(2114));
		assertEquals(2, Blocks.forProtocol(47).legacyVariantId(2114));
		assertEquals(true, Blocks.forProtocol(47).stateById(2127).property(POWERED));
		assertThrows(IllegalArgumentException.class, () -> Blocks.forProtocol(47).stateById(17 << 8));
	}

	@Test
	void registryStatesAreImmutable() {
		BlockState state = Blocks.forProtocol(769).stateById(3000);
		assertThrows(UnsupportedOperationException.class, () -> state.properties().clear());
		assertEquals("OAK_STAIRS[facing=east,half=bottom,shape=straight,waterlogged=false]", state.toString());
	}
}

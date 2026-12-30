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

package de.jpx3.intave.world.section;

import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.UnregisteredBlock;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.opt.PackedIntCube;
import de.jpx3.intave.world.World;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class O1SectionTest {
	private static final BlockState AIR = Blocks.AIR.defaultBlockState();
	private static final BlockState STONE = Blocks.get(Material.STONE).defaultBlockState();

	@Test
	void byteSizeCountsOneReferencePerCell() {
		boolean compressed = System.getProperty("java.vm.compressedOopsMode") != null;
		boolean is32Bit = "32".equals(System.getProperty("sun.arch.data.model"));
		int referenceBytes = compressed || is32Bit ? Integer.BYTES : Long.BYTES;
		assertEquals(4096 * referenceBytes, new O1Section().byteSize());
	}

	@Test
	void newSectionStartsAsAirAndUsesLocalCoordinates() {
		Section section = new O1Section();
		assertSame(AIR, section.stateAt(0, 0, 0));
		assertSame(AIR, section.stateAt(15, 15, 15));

		World world = (x, y, z) -> section;
		section.setStateAt(15, 0, 1, STONE);
		assertSame(STONE, world.knownStateAt(-1, -64, 17));
		assertSame(STONE, world.stateAt(-1, -64, 17));
		assertSame(AIR, new O1Section().stateAt(15, 0, 1));
		assertSame(AIR, section.stateAt(1, 0, 15));
		assertThrows(IndexOutOfBoundsException.class, () -> section.setStateAt(16, 0, 0, STONE));
		assertThrows(IndexOutOfBoundsException.class, () -> section.stateAt(0, -1, 0));
		assertThrows(IndexOutOfBoundsException.class, () -> section.stateAt(0, 1, -1));
	}

	@Test
	void legacyAliasesStoreTheSameGlobalStateAndHash() {
		BlockRegistry legacy = Blocks.forProtocol(47);
		BlockState water = legacy.stateById(128);
		BlockState alias = legacy.stateById(144);
		assertSame(water, new O1Section(alias).stateAt(0, 0, 0));
		Section section = new O1Section();
		Section other = new O1Section();
		section.setStateAt(3, 5, 7, alias);
		other.setStateAt(3, 5, 7, water);
		assertSame(water, section.stateAt(3, 5, 7));
		assertTrue(section.identicalTo(other));
		assertEquals(other.hash(), section.hash());

		PackedIntCube packed = new PackedIntCube(16);
		packed.set(3, 5, 7, water.globalId());
		assertEquals(packed.hash(), section.hash());
	}

	@Test
	void onlyRegisteredStatesCanBeStored() {
		BlockState unregistered = new UnregisteredBlock(Material.STONE).defaultBlockState();
		Section section = new O1Section();
		assertThrows(IllegalStateException.class, () -> new O1Section(unregistered));
		assertThrows(IllegalStateException.class, () -> section.setStateAt(0, 0, 0, unregistered));
		assertSame(AIR, section.stateAt(0, 0, 0));
	}

	@Test
	void mutableCopyHasIndependentContentsAndHash() {
		Section section = new O1Section(STONE);
		long original = section.hash();
		Section copy = section.mutableCopy();
		assertTrue(copy.identicalTo(section));
		assertEquals(original, copy.hash());
		copy.setStateAt(15, 15, 15, AIR);
		assertSame(STONE, section.stateAt(15, 15, 15));
		assertFalse(copy.identicalTo(section));
		assertNotEquals(original, copy.hash());
		copy.setStateAt(15, 15, 15, STONE);
		assertEquals(original, copy.hash());
	}

	@Test
	void mutableViewOnlyReusesAnExclusivelyOwnedSection() {
		Section section = new O1Section();
		assertSame(section, section.mutableView());
		section.retain();
		assertFalse(section.isMutable());
		assertThrows(IllegalStateException.class, () -> section.setStateAt(0, 0, 0, STONE));

		Section view = section.mutableView();
		assertEquals(2, section.referenceCount());
		assertEquals(1, view.referenceCount());
		view.setStateAt(0, 0, 0, STONE);
		assertSame(AIR, section.stateAt(0, 0, 0));
		section.release();
		assertTrue(section.isMutable());
		section.release();
		assertEquals(0, section.referenceCount());
		assertFalse(section.isMutable());
		assertThrows(IllegalStateException.class, section::release);
		assertThrows(IllegalStateException.class, section::retain);
		assertThrows(IllegalStateException.class, section::mutableView);
		assertThrows(IllegalStateException.class, () -> section.stateAt(0, 0, 0));
		assertSame(STONE, view.stateAt(0, 0, 0));
	}
}

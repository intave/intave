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
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class O2SectionTest {
	private static final BlockState AIR = Blocks.AIR.defaultBlockState();
	private static final BlockState STONE = Blocks.get(Material.STONE).defaultBlockState();
	private static final int REFERENCE_BYTES = new O1Section().byteSize() / 4096;

	@Test
	void uniformSectionsOnlyAllocatePackedEntriesWhenTheyChange() {
		O2Section section = new O2Section();
		assertEquals(REFERENCE_BYTES, section.byteSize());
		assertSame(AIR, section.stateAt(15, 15, 15));
		assertThrows(IndexOutOfBoundsException.class, () -> section.stateAt(0, 0, 16));
		assertThrows(IndexOutOfBoundsException.class, () -> section.setStateAt(-1, 0, 0, STONE));
		long emptyHash = section.hash();
		section.setStateAt(0, 0, 0, AIR);
		assertEquals(REFERENCE_BYTES, section.byteSize());

		section.setStateAt(15, 15, 15, STONE);
		assertEquals(512 + 2 * (REFERENCE_BYTES + Short.BYTES), section.byteSize());
		assertNotEquals(emptyHash, section.hash());
		assertSame(STONE, section.stateAt(15, 15, 15));
		section.setStateAt(15, 15, 15, AIR);
		assertEquals(REFERENCE_BYTES, section.byteSize());
		assertEquals(emptyHash, section.hash());
	}

	@Test
	void replacingASingleCellReusesItsPaletteSlot() {
		BlockRegistry registry = Blocks.forProtocol(Blocks.LATEST_PROTOCOL);
		O2Section section = new O2Section(STONE);
		section.setStateAt(3, 5, 7, AIR);
		int bytes = section.byteSize();
		for (int id = 2; id < 1000; id++) {
			BlockState state = registry.stateById(id);
			section.setStateAt(3, 5, 7, state);
			assertSame(state, section.stateAt(3, 5, 7));
			assertEquals(bytes, section.byteSize());
		}
		assertSame(STONE, section.stateAt(3, 5, 8));
	}

	@Test
	void paletteOrderAndLegacyAliasesDoNotAffectContentIdentity() {
		BlockRegistry legacy = Blocks.forProtocol(47);
		BlockState water = legacy.stateById(128);
		BlockState alias = legacy.stateById(144);
		O2Section first = new O2Section();
		O2Section second = new O2Section();
		first.setStateAt(1, 2, 3, alias);
		first.setStateAt(3, 2, 1, STONE);
		second.setStateAt(3, 2, 1, STONE);
		second.setStateAt(1, 2, 3, water);
		assertSame(water, first.stateAt(1, 2, 3));
		assertSame(water, new O2Section(alias).stateAt(0, 0, 0));
		assertSameContents(first, second);
		second.setStateAt(1, 2, 3, STONE);
		assertFalse(first.identicalTo(second));
	}

	@Test
	void packedEntriesAndCountsAreIndependentInMutableViews() {
		O2Section section = new O2Section();
		assertSame(section, section.mutableView());
		section.setStateAt(0, 1, 2, STONE);
		long original = section.hash();
		section.retain();
		assertFalse(section.isMutable());
		assertThrows(IllegalStateException.class, () -> section.setStateAt(0, 1, 2, AIR));
		O2Section view = section.mutableView();
		assertEquals(2, section.referenceCount());
		assertEquals(1, view.referenceCount());
		assertSameContents(section, view);
		view.setStateAt(0, 1, 2, AIR);
		assertEquals(REFERENCE_BYTES, view.byteSize());
		assertSame(STONE, section.stateAt(0, 1, 2));
		assertEquals(original, section.hash());
		section.release();
		section.setStateAt(0, 1, 2, AIR);
		assertEquals(REFERENCE_BYTES, section.byteSize());
		section.release();
		assertThrows(IllegalStateException.class, section::mutableCopy);
		assertThrows(IllegalStateException.class, section::hash);
		assertThrows(IllegalStateException.class, () -> section.stateAt(0, 0, 0));
	}

	@Test
	void matchesDirectReferencesAcrossEveryPaletteWidthAndGlobalIds() {
		BlockRegistry registry = Blocks.forProtocol(Blocks.LATEST_PROTOCOL);
		O1Section direct = new O1Section();
		O2Section packed = new O2Section();
		for (int index = 0; index < 4096; index++) {
			BlockState state = registry.stateById(index + 1);
			int x = index & 15;
			int y = index >> 8;
			int z = (index >> 4) & 15;
			direct.setStateAt(x, y, z, state);
			packed.setStateAt(x, y, z, state);
			int distinct = index + 2;
			if (distinct <= 256) {
				int bits = Integer.SIZE - Integer.numberOfLeadingZeros(distinct - 1);
				assertEquals(bits * 512 + (1 << bits) * (REFERENCE_BYTES + Short.BYTES), packed.byteSize());
			}
			if ((index & (index - 1)) == 0) {
				assertSameContents(direct, packed);
			}
		}
		assertSameContents(direct, packed);
		assertTrue(packed.byteSize() < direct.byteSize());
		O2Section copy = packed.mutableCopy();
		assertSameContents(packed, copy);
		copy.setStateAt(15, 15, 15, AIR);
		assertFalse(copy.identicalTo(packed));
		assertSame(registry.stateById(4096), packed.stateAt(15, 15, 15));
	}

	@Test
	void clearingGlobalIdsInScatteredOrderReleasesPackedStorage() {
		BlockRegistry registry = Blocks.forProtocol(Blocks.LATEST_PROTOCOL);
		O2Section source = new O2Section();
		O1Section direct = new O1Section();
		for (int index = 0; index < 256; index++) {
			source.setStateAt(index & 15, 0, index >> 4, registry.stateById(index + 1));
			direct.setStateAt(index & 15, 0, index >> 4, registry.stateById(index + 1));
		}
		O2Section copy = source.mutableCopy();
		for (int i = 0; i < 4096; i++) {
			int index = i * 1579 & 4095;
			copy.setStateAt(index & 15, index >> 8, (index >> 4) & 15, STONE);
			direct.setStateAt(index & 15, index >> 8, (index >> 4) & 15, STONE);
			if (i % 512 == 0) {
				assertSameContents(direct, copy);
			}
		}
		assertEquals(REFERENCE_BYTES, copy.byteSize());
		assertSameContents(direct, copy);
		assertSame(registry.stateById(256), source.stateAt(15, 0, 15));
		copy.setStateAt(0, 0, 0, AIR);
		assertEquals(512 + 2 * (REFERENCE_BYTES + Short.BYTES), copy.byteSize());
	}

	private static void assertSameContents(Section first, Section second) {
		assertTrue(first.identicalTo(second));
		assertTrue(second.identicalTo(first));
		assertEquals(first.hash(), second.hash());
	}
}

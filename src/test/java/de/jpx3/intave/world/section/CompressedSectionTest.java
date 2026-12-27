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
import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

final class CompressedSectionTest {
	private static final BlockState AIR = Blocks.AIR.defaultBlockState();
	private static final BlockState STONE = Blocks.get(Material.STONE).defaultBlockState();

	@Test
	void sparseWritesSplitAndMergeRunsAcrossLayerBoundaries() {
		for (Section section : new Section[]{new O3Section(), new O4Section()}) {
			O1Section expected = new O1Section();
			int uniformBytes = section.byteSize();
			assertSameContents(expected, section);
			for (int index : new int[]{0, 4095, 255, 257, 256, 255, 256, 257, 4095, 0}) {
				BlockState next = expected.state(index) == AIR ? STONE : AIR;
				write(expected, index, next);
				write(section, index, next);
				assertSameContents(expected, section);
				assertTrue(section.byteSize() <= 32);
			}
			assertEquals(uniformBytes, section.byteSize());
		}
	}

	@Test
	void clusteredAndSparseSectionsUseLessSpaceThanAPackedPalette() {
		O2Section source = new O2Section();
		for (int index = 0; index < 2048; index++) {
			write(source, index, STONE);
		}
		O3Section runs = O3Section.from(source);
		O4Section compressed = O4Section.from(source);
		assertTrue(runs.byteSize() < source.byteSize() / 10);
		assertTrue(compressed.byteSize() <= runs.byteSize());
		write(source, 0, AIR);
		assertSame(STONE, runs.stateAt(0, 0, 0));
		assertSameContents(runs, compressed);
	}

	@Test
	void deltaEncodedRunsPreserveMultiByteIdsAndLayerBoundaries() {
		BlockRegistry registry = Blocks.forProtocol(Blocks.LATEST_PROTOCOL);
		O1Section layers = new O1Section();
		for (int index = 0; index < 4096; index++) {
			write(layers, index, registry.stateById(18000 + index / 8));
		}
		O3Section runs = O3Section.from(layers);
		O4Section compressed = O4Section.from(layers);
		assertTrue(compressed.byteSize() < runs.byteSize());
		assertSameContents(layers, runs);
		assertSameContents(layers, compressed);
		assertSameContents(runs, compressed);
		write(layers, 256, AIR);
		write(compressed, 256, AIR);
		assertSameContents(layers, compressed);
		assertFalse(runs.identicalTo(compressed));
	}

	@Test
	void incompressibleRunDeltasRevertToTheOriginalRuns() {
		BlockRegistry registry = Blocks.forProtocol(Blocks.LATEST_PROTOCOL);
		O1Section source = new O1Section();
		int[] boundaries = {13, 427, 1405, 1473, 1991, 2004, 3519, 4096};
		int[] ids = {991, 2803, 17908, 460, 11041, 6404, 13207, 8712};
		int index = 0;
		for (int run = 0; run < boundaries.length; run++) {
			BlockState state = registry.stateById(ids[run]);
			while (index < boundaries[run]) {
				write(source, index++, state);
			}
		}
		O3Section runs = O3Section.from(source);
		O4Section compressed = O4Section.from(source);
		assertEquals(32, runs.byteSize());
		assertEquals(runs.byteSize(), compressed.byteSize());
		assertSameContents(source, compressed);
		assertSameContents(runs, compressed);
	}

	@Test
	void shuffledStatesRoundTripAcrossBitWidthsAndDirectStorage() {
		BlockRegistry registry = Blocks.forProtocol(Blocks.LATEST_PROTOCOL);
		Random random = new Random(4571);
		for (int distinct : new int[]{2, 3, 5, 9, 17, 33, 65, 129, 256, 257, 513, 1025, 4096}) {
			O1Section source = new O1Section();
			int[] order = new int[4096];
			for (int i = 0; i < order.length; i++) {
				int swap = random.nextInt(i + 1);
				order[i] = order[swap];
				order[swap] = i % distinct;
			}
			for (int i = 0; i < order.length; i++) {
				write(source, i, registry.stateById(18000 + order[i]));
			}
			O3Section packed = O3Section.from(source);
			O4Section compressed = O4Section.from(source);
			assertSameContents(source, packed);
			assertSameContents(source, compressed);
			assertSameContents(packed, compressed);
			assertTrue(packed.byteSize() < source.byteSize());
			assertTrue(compressed.byteSize() <= packed.byteSize());
			for (int index : new int[]{0, 33, 4095}) {
				write(source, index, AIR);
				write(packed, index, AIR);
				write(compressed, index, AIR);
			}
			assertSameContents(source, packed);
			assertSameContents(source, compressed);
		}
	}

	@Test
	void editsSwitchBetweenRunsAndPackedDataWithoutChangingCopies() {
		O1Section source = new O1Section();
		O3Section runs = new O3Section();
		O4Section compressed = new O4Section();
		for (int index = 0; index < 512; index += 2) {
			write(source, index, STONE);
			write(runs, index, STONE);
			write(compressed, index, STONE);
		}
		assertSameContents(source, runs);
		assertSameContents(source, compressed);
		O3Section packedCopy = runs.mutableCopy();
		O4Section compressedCopy = compressed.mutableCopy();
		for (int index = 2; index < 512; index += 2) {
			write(runs, index, AIR);
			write(compressed, index, AIR);
		}
		assertSameContents(source, packedCopy);
		assertSameContents(source, compressedCopy);
		assertTrue(runs.byteSize() < packedCopy.byteSize());
		O1Section sparse = new O1Section();
		write(sparse, 0, STONE);
		assertSameContents(sparse, runs);
		assertSameContents(sparse, compressed);
	}

	@Test
	void repeatingPatternsCompressAndRemainIndependentAcrossReaders() throws Exception {
		O1Section pattern = new O1Section();
		for (int i = 0; i < 4096; i += 2) {
			write(pattern, i, STONE);
		}
		O3Section packed = O3Section.from(pattern);
		O4Section first = O4Section.from(packed);
		assertTrue(first.byteSize() < packed.byteSize() / 2);
		O4Section second = first.mutableCopy();
		second.setStateAt(0, 0, 0, AIR);
		assertFalse(first.identicalTo(second));
		assertNotEquals(first.hash(), second.hash());
		try (var readers = Executors.newFixedThreadPool(2)) {
			var a = readers.submit(() -> verifyAlternatingReads(first, second));
			var b = readers.submit(() -> verifyAlternatingReads(first, second));
			a.get(10, TimeUnit.SECONDS);
			b.get(10, TimeUnit.SECONDS);
		}
		second.setStateAt(0, 0, 0, STONE);
		assertSameContents(first, second);
		assertSameContents(pattern, first);
	}

	private void verifyAlternatingReads(Section first, Section second) {
		for (int i = 0; i < 100; i++) {
			assertSame(STONE, first.stateAt(0, 0, 0));
			assertSame(AIR, second.stateAt(0, 0, 0));
		}
	}

	@Test
	void copiesAndViewsPreserveOwnershipBoundsAndStateValidation() {
		BlockState invalid = new UnregisteredBlock(Material.STONE).defaultBlockState();
		assertThrows(IllegalStateException.class, () -> new O3Section(invalid));
		assertThrows(IllegalStateException.class, () -> new O4Section(invalid));
		for (Section section : new Section[]{new O3Section(STONE), new O4Section(STONE)}) {
			assertSame(section, section.mutableView());
			assertThrows(IndexOutOfBoundsException.class, () -> section.stateAt(0, 16, 0));
			assertThrows(IndexOutOfBoundsException.class, () -> section.setStateAt(0, 0, -1, AIR));
			assertThrows(IllegalStateException.class, () -> section.setStateAt(0, 0, 0, invalid));
			section.setStateAt(1, 2, 3, AIR);
			long hash = section.hash();
			section.retain();
			assertThrows(IllegalStateException.class, () -> section.setStateAt(1, 2, 3, STONE));
			Section view = section.mutableView();
			assertEquals(2, section.referenceCount());
			assertEquals(1, view.referenceCount());
			assertSameContents(section, view);
			view.setStateAt(1, 2, 3, STONE);
			assertSame(AIR, section.stateAt(1, 2, 3));
			assertEquals(hash, section.hash());
			assertFalse(view.identicalTo(section));
			section.release();
			section.release();
			assertThrows(IllegalStateException.class, section::mutableCopy);
			assertThrows(IllegalStateException.class, () -> O3Section.from(section));
			assertThrows(IllegalStateException.class, () -> O4Section.from(section));
			assertSame(STONE, view.stateAt(1, 2, 3));
		}
	}

	private void write(Section section, int index, BlockState state) {
		section.setStateAt(index & 15, index >> 8, (index >> 4) & 15, state);
	}

	private void assertSameContents(Section first, Section second) {
		assertTrue(first.identicalTo(second));
		assertTrue(second.identicalTo(first));
		assertEquals(first.hash(), second.hash());
	}
}

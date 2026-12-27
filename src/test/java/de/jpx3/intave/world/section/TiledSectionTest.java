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

import static org.junit.jupiter.api.Assertions.*;

final class TiledSectionTest {
	private static final BlockState AIR = Blocks.AIR.defaultBlockState();
	private static final BlockState STONE = Blocks.get(Material.STONE).defaultBlockState();
	private static final BlockRegistry REGISTRY = Blocks.forProtocol(Blocks.LATEST_PROTOCOL);

	@Test
	void tryConvertReturnsAnIndependentUniformSection() {
		O2Section source = new O2Section(STONE);
		TiledSection converted = TiledSection.tryConvert(source);
		assertNotNull(converted);
		verify(source, converted);
		write(converted, 0, AIR);
		assertSame(STONE, source.stateAt(0, 0, 0));
	}

	@Test
	void tryConvertRequiresASizeSavingForMixedSections() {
		O2Section source = new O2Section();
		// 96 raw masks and two single-cell boxes exactly match O2's two-state payload.
		for (int tile = 0; tile < 96; tile++) {
			for (int cell = 0; cell < 32; cell++) {
				if ((0xA5A5A5A5 & (1 << cell)) != 0) {
					write(source, cellIndex(tile, cell), STONE);
				}
			}
		}
		write(source, cellIndex(96, 0), STONE);
		TiledSection converted = TiledSection.tryConvert(source);
		assertNotNull(converted);
		assertEquals(source.byteSize() - 2, converted.byteSize());
		verify(source, converted);

		write(source, cellIndex(97, 0), STONE);
		assertNull(TiledSection.tryConvert(source));
		write(source, cellIndex(98, 0), STONE);
		long originalHash = source.hash();
		assertNull(TiledSection.tryConvert(source));
		assertEquals(originalHash, source.hash());
		assertEquals(1, source.referenceCount());
	}

	@Test
	void uniformSectionsCollapseAfterBoundaryEdits() {
		TiledSection section = new TiledSection(STONE);
		O1Section expected = new O1Section(STONE);
		int uniformBytes = section.byteSize();
		for (int index : new int[]{0, 3, 4, 15, 16, 63, 64, 255, 256, 511, 512, 2047, 4095}) {
			write(section, index, AIR);
			write(expected, index, AIR);
			verify(expected, section);
		}
		for (int index = 0; index < 4096; index++) {
			write(section, index, STONE);
		}
		assertEquals(uniformBytes, section.byteSize());
		verify(new O1Section(STONE), section);
	}

	@Test
	void allBoxMasksAndTheirComplementsRoundTrip() {
		for (boolean inverted : new boolean[]{false, true}) {
			O1Section source = new O1Section();
			for (int id = 0; id < 256; id++) {
				int mask = TileShapes.mask((byte) id);
				assertEquals(id, TileShapes.find(mask));
				for (int cell = 0; cell < 32; cell++) {
					boolean filled = (mask & 1 << cell) != 0;
					write(source, cellIndex(id & 127, cell), filled != inverted ? STONE : AIR);
				}
				if ((id & 127) == 127) {
					TiledSection tiled = TiledSection.from(source);
					verify(source, tiled);
					assertTrue(tiled.byteSize() < 512);
				}
			}
		}
		assertEquals(-1, TileShapes.find(0));
		assertEquals(-1, TileShapes.find(0b101));
		assertEquals(-1, TileShapes.find(0x55555555));
	}

	@Test
	void pairedBoxesUseAnExactMatchOnEveryAxis() {
		for (int mask : new int[]{0x00000005, 0x00000101, 0x80000001, 0x55555555}) {
			int pair = TileShapes.findPair(mask);
			assertTrue(pair >= 0);
			assertEquals(mask, TileShapes.mask((byte) pair) | TileShapes.mask((byte) (pair >>> 8)));
		}
		assertEquals(-1, TileShapes.findPair(0));
		assertEquals(-1, TileShapes.findPair(0xA5A5A5A5));
	}

	@Test
	void everyFormatCanFillAll128TilesIncludingTheLastDirectoryKey() {
		BlockState[] palette = new BlockState[32];
		for (int i = 0; i < palette.length; i++) {
			palette[i] = REGISTRY.stateById(18000 + i);
		}
		// Choose disjoint, paired and irregular masks for the two local palette bits.
		int[] low = {0, 1, 0xA5A5A5A5, 5, 1, 1, 5, 1, 5, 0xA5A5A5A5, 0, 0};
		int[] high = {0, 0, 0, 0, 1 << 31, 0x80001000, 0x80001000, 0x5F380AB6, 0x5F380AB6, 0x5F380AB6, 0, 0};
		TileEncoder encoder = new TileEncoder();
		for (int format = TileEncoder.UNIFORM; format <= TileEncoder.BYTES; format++) {
			byte[] slots = new byte[4096];
			for (int i = 0; i < slots.length; i++) {
				int cell = i & 31;
				slots[i] = (byte) switch (format) {
					case TileEncoder.NIBBLES -> cell & 15;
					case TileEncoder.BYTES -> cell;
					default -> (low[format] >>> cell & 1) | ((high[format] >>> cell & 1) << 1);
				};
			}
			assertEquals(format, encoder.encode(slots, 0, new byte[32], 0));
			TiledStorage storage = new TiledStorage(palette, slots);
			for (int tile = 0; tile < 128; tile++) {
				for (int cell = 0; cell < 32; cell++) {
					assertSame(palette[slots[tile * 32 + cell]], storage.state(cellIndex(tile, cell)));
				}
			}
		}
	}

	@Test
	void mixedTileSizesRemainIndependentWhenReorderedByEdits() {
		O1Section source = new O1Section();
		Random random = new Random(80715);
		for (int tile = 0; tile < 128; tile++) {
			for (int cell = 0; cell < 32; cell++) {
				int state = switch (tile % 8) {
					case 0 -> 0;
					case 1 -> cell == 31 ? 1 : 0;
					case 2 -> random.nextInt(2);
					case 3 -> (cell & 1) | ((cell & 4) >> 1);
					case 4 -> cell < 4 ? 2 : random.nextInt(2);
					case 5 -> random.nextInt(4);
					case 6 -> random.nextInt(9);
					default -> cell < 31 ? 0 : 17 + tile % 29;
				};
				write(source, cellIndex(tile, cell), REGISTRY.stateById(18000 + state));
			}
		}
		TiledSection section = TiledSection.from(source);
		verify(source, section);
		O1Section original = source.mutableCopy();
		TiledSection copy = section.mutableCopy();
		for (int change = 0; change < 8192; change++) {
			int index = random.nextInt(4096);
			BlockState state = REGISTRY.stateById(18000 + random.nextInt(change < 4096 ? 48 : 4));
			write(section, index, state);
			write(source, index, state);
			if (change % 127 == 0) {
				verify(source, section);
			}
		}
		verify(source, section);
		verify(original, copy);
		verify(source, TiledSection.from(section));
	}

	@Test
	void incompressibleInputIsBoundedByFlatStorage() {
		for (int distinct : new int[]{2, 4, 16, 17, 64, 127, 128, 129, 256, 257, 4096}) {
			O1Section source = new O1Section();
			O2Section baseline = new O2Section(REGISTRY.stateById(18000));
			for (int i = 0; i < 4096; i++) {
				int index = i * 1579 & 4095;
				BlockState state = REGISTRY.stateById(18000 + i % distinct);
				write(source, index, state);
				write(baseline, index, state);
			}
			TiledSection section = TiledSection.from(source);
			verify(source, section);
			assertTrue(section.byteSize() <= baseline.byteSize());
			TiledSection copy = section.mutableCopy();
			for (int index = 0; index < 4096; index++) {
				write(copy, index, AIR);
			}
			verify(new O1Section(), copy);
			assertEquals(AbstractSection.REFERENCE_BYTES, copy.byteSize());
			verify(source, section);
		}
	}

	@Test
	void growingNoisyTilesFallBackToO2DuringEdits() {
		Random random = new Random(72381);
		TiledSection section = new TiledSection();
		O2Section baseline = new O2Section();
		for (int i = 0; i < 4096; i++) {
			BlockState state = random.nextBoolean() ? STONE : AIR;
			write(section, i, state);
			write(baseline, i, state);
			assertTrue(section.byteSize() <= baseline.byteSize());
		}
		assertEquals(baseline.byteSize(), section.byteSize());
		verify(baseline, section);
		verify(baseline, TiledSection.from(baseline));
	}

	@Test
	void fullPaletteSwitchesToO2WithoutLosingTheTriggeringWrite() {
		O1Section source = new O1Section();
		for (int tile = 0; tile < 128; tile++) {
			BlockState state = REGISTRY.stateById(18000 + tile);
			for (int cell = 0; cell < 32; cell++) {
				write(source, cellIndex(tile, cell), state);
			}
		}
		TiledSection section = TiledSection.tryConvert(source);
		assertNotNull(section);
		assertTrue(section.byteSize() < 128 * (AbstractSection.REFERENCE_BYTES + 2));
		verify(source, section);

		BlockState next = REGISTRY.stateById(18128);
		write(section, 4095, next);
		write(source, 4095, next);
		assertNull(TiledSection.tryConvert(source));
		verify(source, section);
		assertEquals(TiledSection.from(source).byteSize(), section.byteSize());
		verify(source, section.mutableCopy());
	}

	@Test
	void paletteExpansionAndSlotReusePreserveTheContentHash() {
		O1Section source = new O1Section();
		TiledSection section = new TiledSection();
		for (int i = 0; i < 4096; i++) {
			int index = i * 1579 & 4095;
			BlockState state = REGISTRY.stateById(18000 + i);
			write(section, index, state);
			write(source, index, state);
			if (i < 260 || (i & 255) == 255) {
				verify(source, section);
			}
		}
		section = new TiledSection();
		for (int id = 0; id < 1024; id++) {
			BlockState state = REGISTRY.stateById(18000 + id);
			section.setStateAt(7, 9, 5, state);
			assertSame(state, section.stateAt(7, 9, 5));
			assertTrue(section.byteSize() < 256);
		}
	}

	@Test
	void copiesAndViewsRespectBoundsRegistrationAndOwnership() {
		BlockState invalid = new UnregisteredBlock(Material.STONE).defaultBlockState();
		assertThrows(IllegalStateException.class, () -> new TiledSection(invalid));
		TiledSection section = new TiledSection();
		assertSame(section, section.mutableView());
		assertThrows(IndexOutOfBoundsException.class, () -> section.stateAt(-1, 0, 0));
		assertThrows(IndexOutOfBoundsException.class, () -> section.setStateAt(0, 16, 0, STONE));
		assertThrows(IllegalStateException.class, () -> section.setStateAt(0, 0, 0, invalid));
		section.setStateAt(15, 15, 15, STONE);
		TiledSection snapshot = TiledSection.from(O4Section.from(section));
		verify(snapshot, section);
		section.retain();
		assertThrows(IllegalStateException.class, () -> section.setStateAt(0, 0, 0, STONE));
		TiledSection view = section.mutableView();
		assertEquals(2, section.referenceCount());
		assertEquals(1, view.referenceCount());
		view.setStateAt(15, 15, 15, AIR);
		assertFalse(section.identicalTo(view));
		assertNotEquals(view.hash(), section.hash());
		verify(snapshot, section);
		section.release();
		section.release();
		assertThrows(IllegalStateException.class, section::mutableCopy);
		assertThrows(IllegalStateException.class, () -> TiledSection.from(section));
		assertThrows(IllegalStateException.class, () -> TiledSection.tryConvert(section));
		assertThrows(IllegalStateException.class, section::hash);
	}

	private static int cellIndex(int tile, int cell) {
		int x = (tile & 3) * 4 + (cell & 3);
		int z = ((tile >> 2) & 3) * 4 + ((cell >> 2) & 3);
		int y = (tile >> 4) * 2 + (cell >> 4);
		return y * 256 + z * 16 + x;
	}

	private static void write(Section section, int index, BlockState state) {
		section.setStateAt(index & 15, index >> 8, index >> 4 & 15, state);
	}

	private static void verify(Section expected, Section actual) {
		assertTrue(expected.identicalTo(actual));
		assertTrue(actual.identicalTo(expected));
		assertEquals(expected.hash(), actual.hash());
	}
}

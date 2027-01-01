/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.share;

import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.world.PalettedContainer;
import de.jpx3.intave.world.PalettedContainerType;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.packet.wire.chunk.ChunkPacketFixtures.palette;
import static de.jpx3.intave.packet.wire.chunk.ChunkPacketFixtures.varInt;
import static de.jpx3.intave.world.PalettedContainerFixtures.withValue;
import static de.jpx3.intave.world.PalettedContainerType.BIOMES;
import static de.jpx3.intave.world.PalettedContainerType.BLOCK_STATES;
import static org.junit.jupiter.api.Assertions.*;

final class PalettedContainerCodecTest {
	private static PalettedContainerType[] kindsFor(int protocol) {
		return protocol < 757 ? new PalettedContainerType[]{BLOCK_STATES}
			: new PalettedContainerType[]{BLOCK_STATES, PalettedContainerType.biomesForProtocol(protocol)};
	}

	@Test
	void indirectPalettesResolveEveryEntryAndPreservePaddingAcrossFormats() {
		for (int protocol : new int[] {107, 340, 393, 477, 573, 735, 755, 757, 769, 770, 775, 777, 778}) {
			for (PalettedContainerType kind : kindsFor(protocol)) {
				ByteBuf input = Unpooled.buffer(), encoded = Unpooled.buffer();
				try {
					palette(input, protocol, kind != BLOCK_STATES);
					if (protocol >= 735) {
						// The final padded word has unused high bits that must survive an unmodified round trip.
						input.setByte(input.writerIndex() - 8, input.getByte(input.writerIndex() - 8) | 0x80);
					}
					StreamCodec<ByteBuf, ByteBuf, PalettedContainer> codec = PalettedContainer.streamCodec(kind, protocol);
					PalettedContainer decoded = codec.decode(input.duplicate());
					for (int i = 0; i < kind.size(); i++) assertEquals(kind == BLOCK_STATES ? i % 17 * 16 : 200 + i % (protocol < 778 ? 7 : 17), decoded.value(i));
					codec.encode(encoded, decoded);
					assertEquals(input, encoded, "Protocol " + protocol + " " + kind);
					assertEquals(decoded.value(kind == BIOMES ? 45 : 561), decoded.value(1, 2, 3));
				} finally {
					input.release();
					encoded.release();
				}
			}
		}
	}

	@Test
	void partialFinalWordValidatesOnlyItsUsedIndices() {
		ByteBuf input = Unpooled.buffer();
		try {
			// A five-bit block palette has twelve entries per word and four in the last word.
			palette(input, 770, false);
			int lastWord = input.writerIndex() - Long.BYTES;
			input.setLong(lastWord, (-1L << 20) | (16L << 15));
			StreamCodec<ByteBuf, ByteBuf, PalettedContainer> codec = PalettedContainer.streamCodec(BLOCK_STATES, 770);
			assertEquals(16 * 16, codec.decode(input.duplicate()).value(BLOCK_STATES.size() - 1));
			input.setLong(lastWord, 17L << 15);
			assertThrows(IllegalArgumentException.class, () -> codec.decode(input));
		} finally {
			input.release();
		}
	}

	@Test
	void equalityPreservesTheWireHeaderAndUnusedPackedBits() {
		ByteBuf input = Unpooled.buffer();
		try {
			// A 1-bit header is clamped to 4 bits, but must round-trip exactly.
			input.writeByte(4).writeByte(1).writeByte(0).writeZero(2048);
			var codec = PalettedContainer.streamCodec(BLOCK_STATES, 770);
			var standard = codec.decode(input.duplicate());
			input.setByte(0, 1);
			var clamped = codec.decode(input.duplicate());
			assertArrayEquals(standard.values(), clamped.values());
			assertNotEquals(standard, clamped);

			input.clear();
			palette(input, 770, false);
			var original = codec.decode(input.duplicate());
			int lastWord = input.writerIndex() - Long.BYTES;
			input.setLong(lastWord, input.getLong(lastWord) ^ Long.MIN_VALUE);
			var changedPadding = codec.decode(input.duplicate());
			assertArrayEquals(original.values(), changedPadding.values());
			assertNotEquals(original, changedPadding);
		} finally {
			input.release();
		}
	}

	@Test
	void singleBlockStateExpandsToAFourBitPaletteBeforeProtocol757() {
		ByteBuf expected = Unpooled.buffer(), encoded = Unpooled.buffer();
		try {
			expected.writeByte(4).writeByte(1);
			varInt(expected, 300);
			varInt(expected, 256);
			expected.writeZero(256 * Long.BYTES);
			PalettedContainer value = PalettedContainer.uniform(BLOCK_STATES, 300);
			for (int protocol : new int[] {107, 573, 735, 756}) {
				PalettedContainer.streamCodec(BLOCK_STATES, protocol).encode(encoded.clear(), value);
				assertEquals(expected, encoded, "Protocol " + protocol);
			}
		} finally {
			expected.release();
			encoded.release();
		}
	}

	@Test
	void singleValuePalettesOmitStorageAndOnlyOlderProtocolsCarryItsZeroLength() {
		for (int protocol : new int[] {757, 769, 770, 775, 778}) {
			for (PalettedContainerType kind : kindsFor(protocol)) {
				ByteBuf input = Unpooled.buffer(), encoded = Unpooled.buffer();
				try {
					input.writeByte(0);
					varInt(input, 300);
					if (protocol < 770) input.writeByte(0);
					StreamCodec<ByteBuf, ByteBuf, PalettedContainer> codec = PalettedContainer.streamCodec(kind, protocol);
					PalettedContainer value = codec.decode(input.duplicate());
					assertEquals(0, value.bitsPerEntry());
					assertEquals(300, value.value(kind.size() - 1));
					int[] expanded = value.values();
					assertEquals(kind.size(), expanded.length);
					for (int id : expanded) {
						assertEquals(300, id);
					}
					codec.encode(encoded, PalettedContainer.uniform(kind, 300));
					assertEquals(input, encoded);
				} finally {
					input.release();
					encoded.release();
				}
			}
		}
	}

	@Test
	void directPalettesHaveNoLocalIdsAndUseTheCorrectLegacyDummyLength() {
		for (int protocol : new int[] {107, 340, 393, 573, 735, 757, 769, 770, 775, 778}) {
			for (PalettedContainerType kind : kindsFor(protocol)) {
				int bits = kind == BLOCK_STATES ? 13 : protocol < 778 ? 6 : 9;
				int[] values = new int[kind.size()];
				for (int i = 0; i < values.length; i++) values[i] = i & ((1 << bits) - 1);
				ByteBuf expected = Unpooled.buffer(), encoded = Unpooled.buffer();
				try {
					expected.writeByte(bits);
					if (protocol < 393) expected.writeByte(0);
					int words = protocol < 735 ? (kind.size() * bits + 63) / 64 : (kind.size() + 64 / bits - 1) / (64 / bits);
					if (protocol < 770) varInt(expected, words);
					long[] storage = new long[words];
					for (int i = 0; i < values.length; i++) {
						int start = protocol < 735 ? i * bits : i / (64 / bits) * 64 + i % (64 / bits) * bits;
						for (int bit = 0; bit < bits; bit++) if ((values[i] & 1 << bit) != 0) storage[(start + bit) / 64] |= 1L << ((start + bit) % 64);
					}
					for (long word : storage) expected.writeLong(word);
					// These synthetic registries deliberately use the same widths across versions.
					StreamCodec<ByteBuf, ByteBuf, PalettedContainer> codec = PalettedContainer.streamCodec(kind, protocol, bits);
					PalettedContainer decoded = codec.decode(expected.duplicate());
					assertTrue(decoded.withoutPalette());
					assertArrayEquals(values, decoded.values());
					codec.encode(encoded, PalettedContainer.withoutPalette(kind, bits, values));
					assertEquals(expected, encoded, "Protocol " + protocol + " " + kind);
				} finally {
					expected.release();
					encoded.release();
				}
			}
		}
	}

	@Test
	void editedPalettesGrowFromSingleThroughIndirectToDirectWithoutChangingTheOriginal() {
		PalettedContainer original = PalettedContainer.uniform(BIOMES, 0);
		PalettedContainer edited = original;
		for (int i = 1; i <= 8; i++) {
			edited = withValue(edited, i, 200 + i, 8);
		}
		assertTrue(edited.withoutPalette());
		assertEquals(8, edited.bitsPerEntry());
		assertEquals(0, original.value(8));
		for (int i = 1; i <= 8; i++) assertEquals(200 + i, edited.value(i));
		for (int protocol : new int[] {757, 770}) {
			ByteBuf output = Unpooled.buffer();
			try {
				StreamCodec<ByteBuf, ByteBuf, PalettedContainer> codec = PalettedContainer.streamCodec(BIOMES, protocol, 8);
				codec.encode(output, edited);
				assertArrayEquals(edited.values(), codec.decode(output).values());
				assertFalse(output.isReadable());
			} finally { output.release(); }
		}
	}

	@Test
	void valuesAndPaletteArraysAreDefensiveCopies() {
		int[] paletteIds = {5, 7};
		int[] indices = new int[4096];
		indices[15] = 1;
		PalettedContainer palette = PalettedContainer.withPalette(BLOCK_STATES, 4, paletteIds, indices);
		paletteIds[1] = 99;
		indices[15] = 0;
		palette.paletteIds()[1] = 99;
		palette.values()[15] = 99;
		assertEquals(7, palette.value(15));
		assertThrows(IndexOutOfBoundsException.class, () -> palette.value(-1));
		assertThrows(IndexOutOfBoundsException.class, () -> palette.value(16, 0, 0));
		assertThrows(IllegalArgumentException.class, () -> withValue(palette, 0, -1, 15));
		assertThrows(IllegalArgumentException.class, () -> PalettedContainer.withPalette(BLOCK_STATES, 3, new int[]{1}, new int[4096]));
		assertThrows(IllegalArgumentException.class, () -> PalettedContainer.withPalette(BLOCK_STATES, 4, new int[0], new int[4096]));
		assertThrows(IllegalArgumentException.class, () -> PalettedContainer.withoutPalette(BIOMES, 4, new int[63]));
	}

	@Test
	void smallBlockPaletteHeadersStillRequireCompleteFourBitStorageAndValidIndices() {
		StreamCodec<ByteBuf, ByteBuf, PalettedContainer> codec = PalettedContainer.streamCodec(BLOCK_STATES, 774);
		ByteBuf input = Unpooled.buffer();
		try {
			input.writeByte(1).writeByte(2).writeByte(0).writeByte(1).writeZero(2047);
			assertThrows(IllegalArgumentException.class, () -> codec.decode(input.duplicate()));
			input.writeByte(2); // index 2 is outside this two-entry palette
			assertThrows(IllegalArgumentException.class, () -> codec.decode(input.duplicate()));
			input.setByte(input.writerIndex() - 1, 1);
			PalettedContainer value = codec.decode(input);
			assertEquals(1, value.value(4080));
			assertEquals(4, withValue(value, 0, 2, 15).bitsPerEntry());
			input.clear();
			PalettedContainer.streamCodec(BLOCK_STATES, 769).encode(input, value);
			assertEquals(1, input.getUnsignedByte(0));
			assertArrayEquals(value.values(), PalettedContainer.streamCodec(BLOCK_STATES, 769).decode(input).values());
		} finally { input.release(); }
	}

	@Test
	void malformedCountsIndicesRegistryIdsAndTruncatedStorageAreRejected() {
		StreamCodec<ByteBuf, ByteBuf, PalettedContainer> codec = PalettedContainer.streamCodec(BLOCK_STATES, 769);
		ByteBuf input = Unpooled.buffer();
		try {
			input.writeByte(32).writeByte(0); // direct palette with no storage
			assertThrows(IllegalArgumentException.class, () -> codec.decode(input));
			input.clear().writeByte(3).writeByte(0); // empty four-bit local palette
			assertThrows(IllegalArgumentException.class, () -> codec.decode(input));
			input.clear().writeByte(0);
			varInt(input, -1);
			input.writeByte(0);
			assertThrows(IllegalArgumentException.class, () -> codec.decode(input));
			input.clear().writeByte(4);
			varInt(input, 17);
			input.writeZero(17);
			assertThrows(IllegalArgumentException.class, () -> codec.decode(input));
			input.clear().writeByte(4).writeByte(1).writeByte(0);
			varInt(input, 255);
			input.writeZero(2048);
			assertThrows(IllegalArgumentException.class, () -> codec.decode(input));
			input.clear().writeByte(4).writeByte(1).writeByte(0);
			varInt(input, 256);
			input.writeLong(1).writeZero(2040); // index 1 does not exist in a one-entry palette
			assertThrows(IllegalArgumentException.class, () -> codec.decode(input));
			input.clear().writeByte(4).writeByte(1).writeByte(0);
			varInt(input, 256);
			input.writeZero(2047);
			assertThrows(IllegalArgumentException.class, () -> codec.decode(input));
			input.clear().writeByte(13).writeByte(1);
			assertThrows(IllegalArgumentException.class, () -> PalettedContainer.streamCodec(BLOCK_STATES, 340).decode(input));
			input.clear().writeByte(0).writeByte(1).writeByte(0);
			assertThrows(IllegalArgumentException.class, () -> PalettedContainer.streamCodec(BLOCK_STATES, 755).decode(input));
		} finally { input.release(); }
	}

	@Test
	void denseAndPaddedCodecsCanSerializeTheSameStructuredPalette() {
		ByteBuf dense = Unpooled.buffer(), padded = Unpooled.buffer();
		try {
			palette(dense, 573, false);
			PalettedContainer value = PalettedContainer.streamCodec(BLOCK_STATES, 573).decode(dense);
			PalettedContainer.streamCodec(BLOCK_STATES, 735).encode(padded, value);
			assertArrayEquals(value.values(), PalettedContainer.streamCodec(BLOCK_STATES, 735).decode(padded).values());
			assertFalse(padded.isReadable());
		} finally {
			dense.release();
			padded.release();
		}
	}

	@Test
	void legacyStatesUseLittleEndianShortsAndRejectUnrepresentableIds() {
		ByteBuf input = Unpooled.buffer(), output = Unpooled.buffer();
		try {
			input.writeByte(0x34).writeByte(0x12).writeZero(8190);
			PalettedContainer value = PalettedContainer.LEGACY_STREAM_CODEC.decode(input.duplicate());
			assertEquals(0x1234, value.value(0));
			PalettedContainer.LEGACY_STREAM_CODEC.encode(output, value);
			assertEquals(input, output);
			output.clear();
			assertThrows(IllegalArgumentException.class, () -> PalettedContainer.LEGACY_STREAM_CODEC.encode(output, PalettedContainer.uniform(BLOCK_STATES, 65536)));
		} finally {
			input.release();
			output.release();
		}
	}
}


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

package de.jpx3.intave.world;

import de.jpx3.intave.codec.StreamCodec;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Objects;
import java.util.function.LongConsumer;

/**
 * Immutable wire registry IDs, with the palette and packed storage retained for lossless serialization.
 */
public final class PalettedContainer {
	/**
	 * Use for block states in 1.8 (protocol 47) chunk and bulk chunk packets.
	 * Each section stores 4096 little-endian unsigned shorts without a palette header.
	 * In 1.7, LegacyChunkColumn reads and writes block IDs and metadata separately.
	 */
	public static final StreamCodec<ByteBuf, ByteBuf, PalettedContainer> LEGACY_STREAM_CODEC = PalettedContainerCodecs.legacyCodec();

	/**
	 * Use for block states from 1.9 (protocol 107) and section biomes from 1.18 (protocol 757).
	 * Direct palettes use the protocol's default registry bit width when decoding.
	 */
	public static StreamCodec<ByteBuf, ByteBuf, PalettedContainer> streamCodec(PalettedContainerType kind, int protocol) {
		return streamCodec(kind, protocol, kind.registryBits(protocol));
	}

	/**
	 * Use when decoding direct registry IDs with an explicit bit width. For example,
	 * chunk and biome updates can require a wider biome registry than the vanilla default.
	 * Local palettes use the packet header. Encoding uses the container's stored width.
	 */
	public static StreamCodec<ByteBuf, ByteBuf, PalettedContainer> streamCodec(PalettedContainerType kind, int protocol, int registryBits) {
		return PalettedContainerCodecs.streamCodec(kind, protocol, registryBits);
	}

	private final PalettedContainerType kind;
	private final int internalBits, packetBits;
	private final int[] palette;
	private final long[] storage;
	private final boolean padded;
	private final int entriesPerPaddedWord;
	private int cachedHash;

	private PalettedContainer(PalettedContainerType kind, int internalBits, int[] palette, long[] storage, boolean padded) {
		this(kind, internalBits, internalBits, palette, storage, padded);
	}

	// Takes ownership of both arrays. Callers must never modify them after construction.
	PalettedContainer(PalettedContainerType kind, int packetBits, int internalBits, int[] palette, long[] storage, boolean padded) {
		this.kind = Objects.requireNonNull(kind, "kind");
		if (internalBits < 0 || internalBits > 31) {
			throw new IllegalArgumentException("Invalid palette bits: " + internalBits);
		}
		this.packetBits = packetBits;
		this.internalBits = internalBits;
		if (internalBits == 0 ? palette.length != 1 : palette.length != 0 && (internalBits > kind.maximumLocalBits || palette.length > 1 << internalBits)) {
			throw new IllegalArgumentException("Palette size does not match its bits");
		}
		if (storage.length != storageLength(kind.size(), internalBits, padded)) {
			throw new IllegalArgumentException("Invalid packed storage length");
		}
		for (int id : palette) {
			if (id < 0) {
				throw new IllegalArgumentException("Negative palette registry ID");
			}
		}
		this.palette = palette;
		this.storage = storage;
		this.padded = padded;
		// When entries divide a word exactly, dense and padded storage have the same bit offsets.
		this.entriesPerPaddedWord = padded && internalBits != 0 && Long.SIZE % internalBits != 0 ? Long.SIZE / internalBits : 0;
		validatePackedIndices();
	}

	private void validatePackedIndices() {
		if (internalBits == 0 || palette.length == 0 || palette.length == (1 << internalBits)) {
			return;
		}
		if (!padded) {
			for (int i = 0; i < kind.size(); i++) {
				if (index(i) >= palette.length) {
					throw new IllegalArgumentException("Packed index is outside the palette");
				}
			}
			return;
		}
		int entriesPerWord = Long.SIZE / internalBits;
		int mask = (1 << internalBits) - 1;
		int remaining = kind.size();
		for (long word : storage) {
			int entries = Math.min(remaining, entriesPerWord);
			for (int i = 0; i < entries; i++) {
				if ((word & mask) >= palette.length) {
					throw new IllegalArgumentException("Packed index is outside the palette");
				}
				word >>>= internalBits;
			}
			remaining -= entries;
		}
	}

	public static PalettedContainer uniform(PalettedContainerType kind, int wireId) {
		return new PalettedContainer(kind, 0, new int[]{wireId}, new long[0], true);
	}

	/**
	 * Indices use X first, then Z, then Y: y * side * side + z * side + x.
	 */
	public static PalettedContainer withPalette(PalettedContainerType kind, int bits, int[] palette, int[] indices) {
		if (bits < kind.minimumBits || bits > kind.maximumLocalBits || palette.length == 0) {
			throw new IllegalArgumentException("Invalid indirect palette bits");
		}
		return new PalettedContainer(kind, bits, palette.clone(), pack(kind.size(), bits, indices, true), true);
	}

	/**
	 * The bit width must match the protocol's block-state or negotiated biome registry.
	 */
	public static PalettedContainer withoutPalette(PalettedContainerType kind, int bits, int[] registryIds) {
		if (bits <= kind.maximumLocalBits || bits > 31) {
			throw new IllegalArgumentException("Invalid direct palette bits");
		}
		return new PalettedContainer(kind, bits, new int[0], pack(kind.size(), bits, registryIds, true), true);
	}

	public PalettedContainerType kind() {
		return kind;
	}

	public int bitsPerEntry() {
		return internalBits;
	}

	public int byteSize() {
		return palette.length * Integer.BYTES + storage.length * Long.BYTES;
	}

	public int[] paletteIds() {
		return palette.clone();
	}

	public boolean withoutPalette() {
		return palette.length == 0;
	}

	public int size() {
		return kind.size();
	}

	public int value(int x, int y, int z) {
		int side = kind.side();
		requireInBounds(x, side);
		requireInBounds(y, side);
		requireInBounds(z, side);
		return value((y * side + z) * side + x);
	}

	public int value(int index) {
		requireInBounds(index, kind.size());
		if (internalBits == 0) {
			return palette[0];
		}
		int value = index(index);
		return palette.length == 0 ? value : palette[value];
	}

	public int[] values() {
		int[] values = new int[kind.size()];
		if (internalBits == 0) {
			Arrays.fill(values, palette[0]);
			return values;
		}
		for (int i = 0; i < values.length; i++) {
			values[i] = value(i);
		}
		return values;
	}

	@Override
	public String toString() {
		return "PalettedContainer{" +
				"kind=" + kind +
				", bits=" + internalBits +
				", paletteLength=" + palette.length +
				", storageLength=" + storage.length +
				", padded=" + padded +
				"}";
	}

	@Override
	public boolean equals(Object other) {
		if (this == other) {
			return true;
		}
		if (!(other instanceof PalettedContainer)) {
			return false;
		}
		PalettedContainer that = (PalettedContainer) other;
		if (this.cachedHash != 0 && that.cachedHash != 0 && this.cachedHash != that.cachedHash) {
			return false;
		}
		return kind == that.kind && internalBits == that.internalBits && packetBits == that.packetBits && padded == that.padded
			&& Arrays.equals(palette, that.palette) && Arrays.equals(storage, that.storage);
	}

	@Override
	public int hashCode() {
		int hash = cachedHash;
		if (hash == 0) {
			hash = 31 * kind.hashCode() + internalBits;
			hash = 31 * hash + packetBits;
			hash = 31 * hash + Boolean.hashCode(padded);
			hash = 31 * hash + Arrays.hashCode(palette);
			// Fold after mixing the words. Repeated block patterns often have identical 32-bit halves.
			long packedHash = 1;
			for (long word : storage) {
				packedHash = 31 * packedHash + word;
			}
			hash = 31 * hash + Long.hashCode(packedHash);
			cachedHash = hash;
		}
		return hash;
	}

	int[] indices() {
		int[] indices = new int[kind.size()];
		if (internalBits != 0) {
			for (int i = 0; i < indices.length; i++) {
				indices[i] = index(i);
			}
		}
		return indices;
	}

	int paletteSize() {
		return palette.length;
	}

	int paletteId(int index) {
		return palette[index];
	}

	private int index(int index) {
		long value;
		if (entriesPerPaddedWord != 0) {
			int word = index / entriesPerPaddedWord;
			int offset = (index % entriesPerPaddedWord) * internalBits;
			value = storage[word] >>> offset;
		} else {
			int bitIndex = index * internalBits;
			int word = bitIndex >>> 6, offset = bitIndex & 63;
			value = storage[word] >>> offset;
			if (offset + internalBits > Long.SIZE) {
				value |= storage[word + 1] << (Long.SIZE - offset);
			}
		}
		return (int) (value & (1L << internalBits) - 1);
	}

	int widerBiomeRegistryBits() {
		if (!withoutPalette() || kind == PalettedContainerType.BLOCK_STATES || packetBits <= internalBits || packetBits > 31) {
			return 0;
		}
		return storageLength(kind.size(), packetBits, true) > storage.length ? packetBits : 0;
	}

	int wireBits() {
		return packetBits;
	}

	static int storageLength(int size, int bits, boolean padded) {
		if (bits == 0) {
			return 0;
		}
		return padded ? (size + 64 / bits - 1) / (64 / bits) : (size * bits + 63) / 64;
	}

	void forEachPackedWord(boolean padded, LongConsumer consumer) {
		long[] words = storage;
		if (internalBits != 0 && this.padded != padded) {
			words = pack(size(), internalBits, indices(), padded);
		}
		for (long word : words) {
			consumer.accept(word);
		}
	}

	private static void requireInBounds(int index, int size) {
		if (index < 0 || index >= size) {
			throw new IndexOutOfBoundsException("Palette index: " + index);
		}
	}

	static long[] pack(int size, int bits, int[] values, boolean padded) {
		if (values.length != size || bits < 1 || bits > 31) {
			throw new IllegalArgumentException("Invalid packed values");
		}
		long[] storage = new long[storageLength(size, bits, padded)];
		long mask = (1L << bits) - 1;
		for (int i = 0; i < size; i++) {
			long value = values[i];
			if (value < 0 || value > mask) {
				throw new IllegalArgumentException("Value does not fit packed bits");
			}
			int bitIndex = padded ? i / (64 / bits) * 64 + i % (64 / bits) * bits : i * bits;
			int word = bitIndex >>> 6, offset = bitIndex & 63;
			storage[word] |= value << offset;
			if (offset + bits > 64) {
				storage[word + 1] |= value >>> (64 - offset);
			}
		}
		return storage;
	}
}


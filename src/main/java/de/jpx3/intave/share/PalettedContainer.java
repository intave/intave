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

package de.jpx3.intave.share;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable wire registry IDs, with the palette and packed storage retained for lossless serialization.
 */
public final class PalettedContainer {
	/**
	 * 1.8 stores the 4096 block state IDs as little-endian unsigned shorts, without a palette header.
	 */
	public static final StreamCodec<ByteBuf, ByteBuf, PalettedContainer> LEGACY_STREAM_CODEC = StreamCodec.of((output, value) -> {
		if (value.kind != PalettedContainerType.BLOCK_STATES) {
			throw new IllegalArgumentException("Expected block states");
		}
		for (int i = 0; i < value.size(); i++) {
			int id = value.value(i);
			if (id > 0xffff) {
				throw new IllegalArgumentException("Legacy block state exceeds 16 bits");
			}
			output.writeByte(id).writeByte(id >>> 8);
		}
	}, input -> {
		if (input.readableBytes() < 8192) {
			throw new IllegalArgumentException("Truncated legacy block states");
		}
		int[] ids = new int[4096];
		for (int i = 0; i < ids.length; i++) {
			ids[i] = input.readUnsignedByte() | input.readUnsignedByte() << 8;
		}
		return direct(PalettedContainerType.BLOCK_STATES, 16, ids);
	});

	private final PalettedContainerType kind;
	private final int bits, wireBits;
	private final int[] palette;
	private final long[] storage;
	private final boolean padded;
	private final int entriesPerPaddedWord;
	private int cachedHash;

	private PalettedContainer(PalettedContainerType kind, int bits, int[] palette, long[] storage, boolean padded) {
		this(kind, bits, bits, palette, storage, padded);
	}

	private PalettedContainer(PalettedContainerType kind, int wireBits, int bits, int[] palette, long[] storage, boolean padded) {
		this.kind = Objects.requireNonNull(kind, "kind");
		if (bits < 0 || bits > 31) {
			throw new IllegalArgumentException("Invalid palette bits: " + bits);
		}
		this.wireBits = wireBits;
		this.bits = bits;
		if (bits == 0 ? palette.length != 1 : palette.length != 0 && (bits > kind.maximumLocalBits || palette.length > 1 << bits)) {
			throw new IllegalArgumentException("Palette size does not match its bits");
		}
		if (storage.length != storageLength(kind.size(), bits, padded)) {
			throw new IllegalArgumentException("Invalid packed storage length");
		}
		for (int id : palette) {
			if (id < 0) {
				throw new IllegalArgumentException("Negative palette registry ID");
			}
		}
		// The factories and decoder hand off owned arrays. Only indirect() accepts an external palette.
		this.palette = palette;
		this.storage = storage;
		this.padded = padded;
		// When entries divide a word exactly, dense and padded storage have the same bit offsets.
		this.entriesPerPaddedWord = padded && bits != 0 && Long.SIZE % bits != 0 ? Long.SIZE / bits : 0;
		validatePackedIndices();
	}

	private void validatePackedIndices() {
		if (bits == 0 || palette.length == 0 || palette.length == (1 << bits)) {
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
		int entriesPerWord = Long.SIZE / bits;
		int mask = (1 << bits) - 1;
		int remaining = kind.size();
		for (long word : storage) {
			int entries = Math.min(remaining, entriesPerWord);
			for (int i = 0; i < entries; i++) {
				if ((word & mask) >= palette.length) {
					throw new IllegalArgumentException("Packed index is outside the palette");
				}
				word >>>= bits;
			}
			remaining -= entries;
		}
	}

	public static PalettedContainer single(PalettedContainerType kind, int registryId) {
		return new PalettedContainer(kind, 0, new int[]{registryId}, new long[0], true);
	}

	/**
	 * Indices use X first, then Z, then Y: y * side * side + z * side + x.
	 */
	public static PalettedContainer indirect(PalettedContainerType kind, int bits, int[] palette, int[] indices) {
		if (bits < kind.minimumBits || bits > kind.maximumLocalBits || palette.length == 0) {
			throw new IllegalArgumentException("Invalid indirect palette bits");
		}
		return new PalettedContainer(kind, bits, palette.clone(), pack(kind.size(), bits, indices, true), true);
	}

	/**
	 * The bit width must match the protocol's block-state or negotiated biome registry.
	 */
	public static PalettedContainer direct(PalettedContainerType kind, int bits, int[] registryIds) {
		if (bits <= kind.maximumLocalBits || bits > 31) {
			throw new IllegalArgumentException("Invalid direct palette bits");
		}
		return new PalettedContainer(kind, bits, new int[0], pack(kind.size(), bits, registryIds, true), true);
	}

	public PalettedContainerType kind() {
		return kind;
	}

	public int size() {
		return kind.size();
	}

	public int bitsPerEntry() {
		return bits;
	}

	public int byteSize() {
		return palette.length * Integer.BYTES + storage.length * Long.BYTES;
	}

	public int[] paletteIds() {
		return palette.clone();
	}

	public boolean direct() {
		return palette.length == 0;
	}

	int widerBiomeRegistryBits() {
		if (!direct() || kind == PalettedContainerType.BLOCK_STATES || wireBits <= bits || wireBits > 31) {
			return 0;
		}
		return storageLength(kind.size(), wireBits, true) > storage.length ? wireBits : 0;
	}

	public int value(int index) {
		checkIndex(index, kind.size());
		if (bits == 0) {
			return palette[0];
		}
		int value = index(index);
		return palette.length == 0 ? value : palette[value];
	}

	public int value(int x, int y, int z) {
		int side = kind == PalettedContainerType.BIOMES ? 4 : 16;
		checkIndex(x, side);
		checkIndex(y, side);
		checkIndex(z, side);
		return value((y * side + z) * side + x);
	}

	public int[] values() {
		int[] values = new int[kind.size()];
		if (bits == 0) {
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
				", bits=" + bits +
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
		return kind == that.kind && bits == that.bits && wireBits == that.wireBits && padded == that.padded
			&& Arrays.equals(palette, that.palette) && Arrays.equals(storage, that.storage);
	}

	@Override
	public int hashCode() {
		int hash = cachedHash;
		if (hash == 0) {
			hash = 31 * kind.hashCode() + bits;
			hash = 31 * hash + wireBits;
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

	/**
	 * Returns a replacement, using directBits if growing the local palette requires the global registry.
	 */
	public PalettedContainer withValue(int index, int registryId, int directBits) {
		checkIndex(index, kind.size());
		if (registryId < 0) {
			throw new IllegalArgumentException("Negative registry ID");
		}
		if (value(index) == registryId) {
			return this;
		}
		if (direct()) {
			int[] values = values();
			values[index] = registryId;
			return new PalettedContainer(kind, wireBits, bits, palette, pack(kind.size(), bits, values, true), true);
		}
		int entry = -1;
		for (int i = 0; i < palette.length; i++) {
			if (palette[i] == registryId) {
				entry = i;
				break;
			}
		}
		int[] newPalette = palette;
		if (entry < 0) {
			entry = palette.length;
			newPalette = Arrays.copyOf(palette, entry + 1);
			newPalette[entry] = registryId;
		}
		int newBits = Math.max(kind.minimumBits, 32 - Integer.numberOfLeadingZeros(newPalette.length - 1));
		if (newBits > kind.maximumLocalBits) {
			int[] values = values();
			values[index] = registryId;
			return direct(kind, directBits, values);
		}
		int[] indices = indices();
		indices[index] = entry;
		return indirect(kind, Math.max(bits, newBits), newPalette, indices);
	}

	public static StreamCodec<ByteBuf, ByteBuf, PalettedContainer> streamCodec(PalettedContainerType kind, int protocol) {
		return streamCodec(kind, protocol, kind.registryBits(protocol));
	}

	static StreamCodec<ByteBuf, ByteBuf, PalettedContainer> streamCodec(PalettedContainerType kind, int protocol, int registryBits) {
		if (registryBits < 1 || registryBits > 31) {
			throw new IllegalArgumentException("Invalid registry width");
		}
		if (protocol < 107 || kind != PalettedContainerType.BLOCK_STATES && (protocol < 757 || kind != PalettedContainerType.biomesForProtocol(protocol))) {
			throw new IllegalArgumentException("Palettes are absent in this protocol");
		}
		boolean padded = protocol >= 735;
		boolean lengthPrefixed = protocol < 770;
		boolean globalLength = protocol < 393;
		return StreamCodec.of((output, value) -> {
			if (value.kind != kind) {
				throw new IllegalArgumentException("Wrong palette kind");
			}
			PalettedContainer encoded = value;
			if (value.bits == 0 && protocol < 757) {
				encoded = indirect(kind, kind.minimumBits, value.palette, new int[kind.size()]);
			}
			int localBits = kind.localBits(encoded.wireBits, protocol);
			output.writeByte(localBits == (encoded.direct() ? -1 : encoded.bits) ? encoded.wireBits : encoded.bits);
			if (encoded.bits == 0) {
				ByteBufStreamCodecs.VARINT.encode(output, encoded.palette[0]);
			} else if (encoded.palette.length != 0) {
				ByteBufStreamCodecs.VARINT.encode(output, encoded.palette.length);
				for (int id : encoded.palette) {
					ByteBufStreamCodecs.VARINT.encode(output, id);
				}
			} else if (globalLength) {
				ByteBufStreamCodecs.VARINT.encode(output, 0);
			}
			long[] data = encoded.padded == padded ? encoded.storage : pack(kind.size(), encoded.bits, encoded.indices(), padded);
			if (lengthPrefixed) {
				ByteBufStreamCodecs.VARINT.encode(output, data.length);
			}
			for (long word : data) {
				output.writeLong(word);
			}
		}, input -> {
			int wireBits = input.readUnsignedByte();
			int bits = kind.localBits(wireBits, protocol);
			int[] palette;
			if (bits == 0) {
				palette = new int[]{ByteBufStreamCodecs.VARINT.decode(input)};
			} else if (bits > 0) {
				int count = ByteBufStreamCodecs.count(input, Math.min(1 << bits, input.readableBytes()));
				if (count == 0) {
					throw new IllegalArgumentException("Empty local palette");
				}
				palette = new int[count];
				for (int i = 0; i < count; i++) {
					palette[i] = ByteBufStreamCodecs.VARINT.decode(input);
				}
			} else {
				bits = registryBits;
				palette = new int[0];
				if (globalLength && ByteBufStreamCodecs.VARINT.decode(input) != 0) {
					throw new IllegalArgumentException("Nonempty global palette");
				}
			}
			if (lengthPrefixed && !input.isReadable()) {
				throw new IllegalArgumentException("Missing packed storage length");
			}
			int declared = lengthPrefixed ? ByteBufStreamCodecs.VARINT.decode(input) : -1;
			int length = storageLength(kind.size(), bits, padded);
			if (lengthPrefixed && declared != length) {
				// A negotiated biome registry can have a different size. Its width and
				// the explicit word count must agree before reading any storage.
				if (kind == PalettedContainerType.BLOCK_STATES || palette.length != 0 || wireBits > 31
						|| declared != storageLength(kind.size(), wireBits, padded)) {
					throw new IllegalArgumentException("Invalid packed storage length");
				}
				bits = wireBits;
				length = declared;
			}
			if (length > input.readableBytes() / Long.BYTES) {
				throw new IllegalArgumentException("Truncated packed storage");
			}
			long[] storage = new long[length];
			for (int i = 0; i < length; i++) {
				storage[i] = input.readLong();
			}
			return new PalettedContainer(kind, wireBits, bits, palette, storage, padded);
		});
	}

	private int[] indices() {
		int[] indices = new int[kind.size()];
		if (bits != 0) {
			for (int i = 0; i < indices.length; i++) {
				indices[i] = index(i);
			}
		}
		return indices;
	}

	private int index(int index) {
		long value;
		if (entriesPerPaddedWord != 0) {
			int word = index / entriesPerPaddedWord;
			int offset = (index % entriesPerPaddedWord) * bits;
			value = storage[word] >>> offset;
		} else {
			int bitIndex = index * bits;
			int word = bitIndex >>> 6, offset = bitIndex & 63;
			value = storage[word] >>> offset;
			if (offset + bits > Long.SIZE) {
				value |= storage[word + 1] << (Long.SIZE - offset);
			}
		}
		return (int) (value & (1L << bits) - 1);
	}

	private static int storageLength(int size, int bits, boolean padded) {
		if (bits == 0) {
			return 0;
		}
		return padded ? (size + 64 / bits - 1) / (64 / bits) : (size * bits + 63) / 64;
	}

	private static void checkIndex(int index, int size) {
		if (index < 0 || index >= size) {
			throw new IndexOutOfBoundsException("Palette index: " + index);
		}
	}

	private static long[] pack(int size, int bits, int[] values, boolean padded) {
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


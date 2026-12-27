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

import com.github.luben.zstd.Zstd;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.state.BlockState;

import java.util.Arrays;

import static de.jpx3.intave.world.section.AbstractSection.SIDE;
import static de.jpx3.intave.world.section.AbstractSection.VOLUME;

/** Immutable so that section copies only need to replace their storage on a write. */
final class EncodedStates {
	private static final ThreadLocal<Decoder> DECODER = ThreadLocal.withInitial(Decoder::new);
	private static final ThreadLocal<byte[]> COMPRESSION_BUFFER = ThreadLocal.withInitial(
		() -> new byte[(int) Zstd.compressBound(VOLUME * Integer.BYTES)]
	);

	private final int idBytes;
	// Zero bits denotes runs. For packed data, a zero palette count denotes direct IDs.
	private final int bits;
	private final int count;
	private final int rawSize;
	private final byte[] data;

	private EncodedStates(int idBytes, int bits, int count, byte[] raw, boolean useZstd) {
		this.idBytes = idBytes;
		this.bits = bits;
		this.count = count;
		rawSize = raw.length;
		if (useZstd && rawSize >= 32) {
			// Turn repeated run lengths and state sequences into repeated byte differences.
			if (bits == 0) {
				int stride = Short.BYTES + idBytes;
				for (int i = rawSize - 1; i >= stride; i--) {
					raw[i] -= raw[i - stride];
				}
			}
			byte[] buffer = COMPRESSION_BUFFER.get();
			int size = (int) Zstd.compress(buffer, raw, 6);
			if (size < rawSize) {
				data = Arrays.copyOf(buffer, size);
				return;
			}
			restoreRuns(raw);
		}
		data = raw;
	}

	private void restoreRuns(byte[] raw) {
		if (bits == 0) {
			int stride = Short.BYTES + idBytes;
			for (int i = stride; i < rawSize; i++) {
				raw[i] += raw[i - stride];
			}
		}
	}

	private byte[] decoded() {
		return data.length == rawSize ? data : DECODER.get().decode(this);
	}

	// Keep two reusable buffers so decoding the second operand of sameStates preserves the first.
	private static final class Decoder {
		private byte[] currentData;
		private byte[] currentRaw;
		private byte[] previousData;
		private byte[] previousRaw;

		byte[] decode(EncodedStates states) {
			if (currentData == states.data) {
				return currentRaw;
			}
			byte[] raw = previousRaw;
			if (previousData != states.data) {
				previousData = null;
				if (raw == null || raw.length < states.rawSize) {
					raw = new byte[states.rawSize];
				}
				Zstd.decompress(raw, states.data);
				states.restoreRuns(raw);
			}
			previousData = currentData;
			previousRaw = currentRaw;
			currentData = states.data;
			currentRaw = raw;
			return raw;
		}
	}

	int byteSize() {
		return data.length;
	}

	boolean sameStates(EncodedStates other) {
		// Slots are assigned by first occurrence, independent of write order.
		if (this == other) {
			return true;
		}
		if (bits != other.bits || count != other.count || idBytes != other.idBytes || rawSize != other.rawSize) {
			return false;
		}
		if (data.length == rawSize && other.data.length == rawSize) {
			return Arrays.equals(data, other.data);
		}
		if (Arrays.equals(data, other.data)) {
			return true;
		}
		byte[] left = decoded();
		byte[] right = other.decoded();
		for (int i = 0; i < rawSize; i++) {
			if (left[i] != right[i]) {
				return false;
			}
		}
		return true;
	}

	BlockState state(int index) {
		byte[] raw = decoded();
		if (bits != 0) {
			return Blocks.stateByGlobalId(packedId(raw, index));
		}
		int low = 0;
		int high = count - 1;
		while (low < high) {
			int mid = (low + high) >>> 1;
			if (index > runEnd(raw, mid)) {
				low = mid + 1;
			} else {
				high = mid;
			}
		}
		return Blocks.stateByGlobalId(readId(raw, low * (Short.BYTES + idBytes) + Short.BYTES));
	}

	private void unpack(int[] ids) {
		byte[] raw = decoded();
		if (bits != 0) {
			for (int index = 0; index < ids.length; index++) {
				ids[index] = packedId(raw, index);
			}
			return;
		}
		int start = 0;
		for (int run = 0; run < count; run++) {
			int end = runEnd(raw, run) + 1;
			int id = readId(raw, run * (Short.BYTES + idBytes) + Short.BYTES);
			Arrays.fill(ids, start, end, id);
			start = end;
		}
	}

	private int runEnd(byte[] raw, int run) {
		int offset = run * (Short.BYTES + idBytes);
		return (raw[offset] & 255) | ((raw[offset + 1] & 255) << 8);
	}

	private int packedId(byte[] raw, int index) {
		int bit = index * bits;
		int offset = count * idBytes + (bit >>> 3);
		int value = (raw[offset++] & 255) >>> (bit & 7);
		for (int shift = 8 - (bit & 7); shift < bits; shift += 8) {
			value |= (raw[offset++] & 255) << shift;
		}
		value &= -1 >>> (Integer.SIZE - bits);
		return count == 0 ? value : readId(raw, value * idBytes);
	}

	private int readId(byte[] raw, int offset) {
		int value = raw[offset] & 255;
		for (int i = 1; i < idBytes; i++) {
			value |= (raw[offset + i] & 255) << (i * 8);
		}
		return value;
	}

	static final class Encoder {
		private final int[] ids = new int[VOLUME];
		private final int[] palette = new int[VOLUME];
		private final short[] slots = new short[VOLUME];
		private final short[] lookup = new short[VOLUME * 2];

		void read(Section source) {
			int index = 0;
			for (int y = 0; y < SIDE; y++) {
				for (int z = 0; z < SIDE; z++) {
					for (int x = 0; x < SIDE; x++) {
						ids[index++] = source.stateAt(x, y, z).globalId();
					}
				}
			}
		}

		void read(EncodedStates source) {
			source.unpack(ids);
		}

		void fill(BlockState state) {
			Arrays.fill(ids, state.globalId());
		}

		void set(int index, BlockState state) {
			ids[index] = state.globalId();
		}

		BlockState firstState() {
			return Blocks.stateByGlobalId(ids[0]);
		}

		EncodedStates encode(boolean useZstd) {
			int runs = 1;
			int max = ids[0];
			for (int i = 1; i < VOLUME; i++) {
				if (ids[i] != ids[i - 1]) {
					runs++;
					max = Math.max(max, ids[i]);
				}
			}
			if (runs == 1) {
				return null;
			}

			int directBits = Integer.SIZE - Integer.numberOfLeadingZeros(max);
			int idBytes = (directBits + 7) >>> 3;
			int runSize = runs * (Short.BYTES + idBytes);
			// A non-uniform packed section needs at least one bit per cell.
			if (runSize <= VOLUME / 8) {
				return runs(runs, idBytes, useZstd);
			}
			int count = buildPalette();
			int slotBits = Integer.SIZE - Integer.numberOfLeadingZeros(count - 1);
			int paletteSize = count * idBytes + slotBits * (VOLUME / 8);
			int directSize = directBits * (VOLUME / 8);
			if (runSize <= Math.min(paletteSize, directSize)) {
				return runs(runs, idBytes, useZstd);
			}
			if (paletteSize < directSize) {
				return packed(count, idBytes, slotBits, useZstd);
			}
			return packed(0, idBytes, directBits, useZstd);
		}

		private int buildPalette() {
			Arrays.fill(lookup, (short) 0);
			int count = 0;
			for (int index = 0; index < VOLUME; index++) {
				int id = ids[index];
				int bucket = (id * 0x9E3779B9) >>> Integer.numberOfLeadingZeros(lookup.length - 1);
				while (lookup[bucket] != 0 && palette[lookup[bucket] - 1] != id) {
					bucket = (bucket + 1) & (lookup.length - 1);
				}
				if (lookup[bucket] == 0) {
					palette[count++] = id;
					lookup[bucket] = (short) count;
				}
				slots[index] = (short) (lookup[bucket] - 1);
			}
			return count;
		}

		private EncodedStates runs(int count, int idBytes, boolean useZstd) {
			byte[] raw = new byte[count * (Short.BYTES + idBytes)];
			int offset = 0;
			for (int end = 0; end < VOLUME; end++) {
				if (end + 1 == VOLUME || ids[end] != ids[end + 1]) {
					raw[offset++] = (byte) end;
					raw[offset++] = (byte) (end >>> 8);
					offset = writeId(raw, offset, ids[end], idBytes);
				}
			}
			return new EncodedStates(idBytes, 0, count, raw, useZstd);
		}

		private EncodedStates packed(int count, int idBytes, int bits, boolean useZstd) {
			byte[] raw = new byte[count * idBytes + bits * (VOLUME / 8)];
			int offset = 0;
			for (int i = 0; i < count; i++) {
				offset = writeId(raw, offset, palette[i], idBytes);
			}
			long pending = 0;
			int buffered = 0;
			for (int index = 0; index < VOLUME; index++) {
				int value = count == 0 ? ids[index] : slots[index];
				pending |= (long) value << buffered;
				buffered += bits;
				while (buffered >= 8) {
					raw[offset++] = (byte) pending;
					pending >>>= 8;
					buffered -= 8;
				}
			}
			return new EncodedStates(idBytes, bits, count, raw, useZstd);
		}

		private int writeId(byte[] raw, int offset, int id, int width) {
			for (int i = 0; i < width; i++) {
				raw[offset++] = (byte) (id >>> (i * 8));
			}
			return offset;
		}
	}
}

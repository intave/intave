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

import de.jpx3.intave.block.state.BlockState;

import java.util.Arrays;

import static de.jpx3.intave.world.section.AbstractSection.REFERENCE_BYTES;
import static de.jpx3.intave.world.section.AbstractSection.VOLUME;
import static de.jpx3.intave.world.section.TileEncoder.*;

final class TiledStorage {
	static final int MAX_STATES = 128;
	private static final int TILE_COUNT = VOLUME / TILE_SIZE;
	private static final ThreadLocal<Editor> EDITOR = ThreadLocal.withInitial(Editor::new);

	private BlockState[] palette;
	private short[] uses;
	private int distinct;
	private byte[] data;

	// Each half has two bit planes. 00 is palette[0], 01 a box, 10 a raw bit mask,
	// and 11 an entry in the directory for all other formats.
	private final long[] masks = new long[4];
	private byte lowerBoxes;
	private byte lowerBinary;
	private byte lowerOther;
	private short binaryStart;
	private short directoryStart;
	private short recordsStart;
	// Each byte holds 128 minus the exclusive end key for one format.
	private long limits;
	private long firstOffsets;
	private long lastOffsets;

	TiledStorage(BlockState initial) {
		palette = new BlockState[]{initial, null};
		uses = new short[]{VOLUME, 0};
		distinct = 1;
		data = new byte[0];
	}

	TiledStorage(TiledStorage source) {
		palette = source.palette.clone();
		distinct = source.distinct;
		data = source.data.clone();
		System.arraycopy(source.masks, 0, masks, 0, masks.length);
		lowerBoxes = source.lowerBoxes;
		lowerBinary = source.lowerBinary;
		lowerOther = source.lowerOther;
		binaryStart = source.binaryStart;
		directoryStart = source.directoryStart;
		recordsStart = source.recordsStart;
		limits = source.limits;
		firstOffsets = source.firstOffsets;
		lastOffsets = source.lastOffsets;
	}

	TiledStorage(BlockState[] palette, byte[] slots) {
		this.palette = palette;
		distinct = palette.length;
		Editor editor = EDITOR.get();
		byte[] records = new byte[VOLUME];
		for (int tile = 0; tile < TILE_COUNT; tile++) {
			int offset = tile * TILE_SIZE;
			int format = editor.encoder.encode(slots, offset, records, offset);
			editor.entries[tile] = format == UNIFORM ? records[offset] : entry(format, offset);
		}
		pack(editor, records, -1);
	}

	// Rearrange YZX bits so the low five address a 4 x 2 x 4 tile.
	static int position(int index) {
		return (index & 0xE00) | ((index & 0xC0) << 1) | ((index & 12) << 3)
			| ((index & 256) >>> 4) | ((index & 48) >>> 2) | (index & 3);
	}

	BlockState state(int index) {
		int tile = (index >>> 5 & 112) | (index >>> 4 & 12) | (index >>> 2 & 3);
		int cell = (index >>> 4 & 16) | (index >>> 2 & 12) | (index & 3);
		return palette[read(address(tile), cell)];
	}

	// One population count gives the number of preceding tiles of the same kind.
	private int address(int tile) {
		int half = tile >>> 6;
		long a = masks[half * 2];
		long b = masks[half * 2 + 1];
		long bit = 1L << tile;
		long before = bit - 1;
		if ((b & bit) == 0) {
			if ((a & bit) == 0) {
				return 0;
			}
			int rank = Long.bitCount(a & ~b & before) + half * lowerBoxes;
			return entry(BOX, 2 * rank);
		}
		if ((a & bit) == 0) {
			int rank = Long.bitCount(b & ~a & before) + half * lowerBinary;
			return entry(BINARY, binaryStart + 5 * rank);
		}
		int rank = Long.bitCount(a & b & before) + half * lowerOther;
		int key = data[directoryStart + rank];
		return key < 0 ? ~key : otherAddress(key);
	}

	// The low half holds a byte offset, or the palette slot for a uniform tile.
	private static int entry(int format, int offset) {
		return (format << 16) | offset;
	}

	private int otherAddress(int key) {
		// Adding the key to all eight limits sets a high bit for every preceding
		// format. A key is at most 127, so the addition cannot carry between bytes.
		long passed = (limits + key * 0x0101010101010101L) & 0x8080808080808080L;
		int preceding = Long.bitCount(passed);
		if (preceding == 0) {
			return entry(BOX_PAIR, recordsStart + key * size(BOX_PAIR));
		}
		int format = BOX_PAIR + preceding;
		long offsets = preceding <= 4 ? firstOffsets : lastOffsets;
		int base = (short) (offsets >>> (((preceding - 1) & 3) * 16));
		return entry(format, base + key * size(format));
	}

	private int read(int address, int cell) {
		int format = address >>> 16;
		int offset = address & 65535;
		if (format == UNIFORM) {
			return offset;
		}
		if (format == BOX) {
			return data[offset] >>> (box(offset + 1, cell) * 4) & 15;
		}
		if (format == BINARY) {
			return data[offset] >>> (bit(offset + 1, cell) * 4) & 15;
		}
		return readOther(format, offset, cell);
	}

	private int box(int offset, int cell) {
		return TileShapes.mask(data[offset]) >>> cell & 1;
	}

	private int pair(int offset, int cell) {
		return (TileShapes.mask(data[offset]) | TileShapes.mask(data[offset + 1])) >>> cell & 1;
	}

	private int bit(int offset, int cell) {
		return data[offset + (cell >>> 3)] >>> (cell & 7) & 1;
	}

	private int readOther(int format, int offset, int cell) {
		int low;
		int high;
		switch (format) {
			case BOX_PAIR:
				return data[offset] >>> (pair(offset + 1, cell) * 4) & 15;
			case TWO_BOXES:
				low = box(offset + 2, cell);
				high = box(offset + 3, cell);
				break;
			case BOX_AND_PAIR:
				low = box(offset + 2, cell);
				high = pair(offset + 3, cell);
				break;
			case TWO_PAIRS:
				low = pair(offset + 2, cell);
				high = pair(offset + 4, cell);
				break;
			case BOX_AND_BITS:
				low = box(offset + 2, cell);
				high = bit(offset + 3, cell);
				break;
			case PAIR_AND_BITS:
				low = pair(offset + 2, cell);
				high = bit(offset + 4, cell);
				break;
			case QUAD:
				low = bit(offset + 2, cell);
				high = bit(offset + 6, cell);
				break;
			case NIBBLES:
				return data[offset + (cell >>> 1)] >>> ((cell & 1) * 4) & 15;
			case BYTES:
				return data[offset + cell];
			default:
				throw new AssertionError(format);
		}
		return data[offset + high] >>> (low * 4) & 15;
	}

	boolean isUniform() {
		return distinct == 1;
	}

	boolean smallerThanO2() {
		int bits = Integer.SIZE - Integer.numberOfLeadingZeros(distinct - 1);
		int flatBytes = bits * (VOLUME / 8) + (1 << bits) * (REFERENCE_BYTES + Short.BYTES);
		return byteSize() < flatBytes;
	}

	// Return false only when this write needs a larger palette than we can address.
	boolean replace(int index, BlockState state) {
		int position = position(index);
		int tile = position >>> 5;
		int address = address(tile);
		int old = read(address, position & 31);
		// Bulk loads and copies only need counts on their first edit.
		if (uses == null) {
			uses = new short[palette.length];
			for (int i = 0; i < TILE_COUNT; i++) {
				int record = address(i);
				for (int cell = 0; cell < TILE_SIZE; cell++) {
					uses[read(record, cell)]++;
				}
			}
		}

		int slot = findSlot(state, old);
		if (slot == MAX_STATES) {
			return false;
		}
		if (slot == old) {
			palette[slot] = state;
			return true;
		}
		if (--uses[old] == 0) {
			palette[old] = null;
			distinct--;
		}
		if (uses[slot]++ == 0) {
			palette[slot] = state;
			distinct++;
		}
		if (distinct == 1) {
			return true;
		}

		Editor editor = EDITOR.get();
		for (int cell = 0; cell < TILE_SIZE; cell++) {
			editor.slots[cell] = (byte) read(address, cell);
		}
		editor.slots[position & 31] = (byte) slot;
		int format = editor.encoder.encode(editor.slots, 0, editor.record, 0);
		if (format != UNIFORM && format == (address >>> 16)) {
			System.arraycopy(editor.record, 0, data, address & 65535, size(format));
		} else {
			for (int i = 0; i < TILE_COUNT; i++) {
				editor.entries[i] = address(i);
			}
			editor.entries[tile] = format == UNIFORM ? editor.record[0] : entry(format, 0);
			pack(editor, data, tile);
		}
		return true;
	}

	private int findSlot(BlockState state, int old) {
		int free = uses[old] == 1 ? old : -1;
		for (int slot = 0; slot < palette.length; slot++) {
			if (palette[slot] == state) {
				return slot;
			}
			if (free == -1 && palette[slot] == null) {
				free = slot;
			}
		}
		if (free == -1) {
			free = palette.length;
			if (free < MAX_STATES) {
				int length = Math.min(MAX_STATES, free + Math.max(2, free / 4));
				palette = Arrays.copyOf(palette, length);
				uses = Arrays.copyOf(uses, length);
			}
		}
		return free;
	}

	// Repack only when a tile changes format. Unchanged tiles are copied in encoded form.
	private void pack(Editor editor, byte[] source, int changed) {
		Arrays.fill(masks, 0L);
		Arrays.fill(editor.counts, 0);
		int others = 0;
		for (int tile = 0; tile < TILE_COUNT; tile++) {
			int address = editor.entries[tile];
			if (address == 0) {
				continue;
			}
			int format = address >>> 16;
			editor.counts[format]++;
			int half = (tile >>> 6) * 2;
			if (format != BINARY) {
				masks[half] |= 1L << tile;
			}
			if (format != BOX) {
				masks[half + 1] |= 1L << tile;
			}
			if (format != BOX && format != BINARY) {
				others++;
			}
		}
		lowerBoxes = (byte) Long.bitCount(masks[0] & ~masks[1]);
		lowerBinary = (byte) Long.bitCount(masks[1] & ~masks[0]);
		lowerOther = (byte) Long.bitCount(masks[0] & masks[1]);
		binaryStart = (short) (editor.counts[BOX] * size(BOX));
		directoryStart = (short) (binaryStart + editor.counts[BINARY] * size(BINARY));
		recordsStart = (short) (directoryStart + others);

		int length = recordsStart;
		int keys = 0;
		limits = 0;
		firstOffsets = 0;
		lastOffsets = 0;
		editor.offsets[BOX] = 0;
		editor.offsets[BINARY] = binaryStart;
		for (int format = BOX_PAIR; format <= BYTES; format++) {
			editor.keys[format] = keys;
			editor.offsets[format] = length;
			keys += editor.counts[format];
			length += editor.counts[format] * size(format);
			if (format != BYTES) {
				int i = format - BOX_PAIR;
				limits |= (long) (TILE_COUNT - keys) << (i * 8);
				// Precompute the base for the next format with the global key as its index.
				int base = length - keys * size(format + 1);
				if (i < 4) {
					firstOffsets |= (long) (base & 65535) << (i * 16);
				} else {
					lastOffsets |= (long) (base & 65535) << ((i - 4) * 16);
				}
			}
		}

		data = new byte[length];
		int directory = directoryStart;
		for (int tile = 0; tile < TILE_COUNT; tile++) {
			int address = editor.entries[tile];
			int format = address >>> 16;
			if (format == UNIFORM) {
				if (address != 0) {
					data[directory++] = (byte) ~address;
				}
				continue;
			}
			if (format >= BOX_PAIR) {
				data[directory++] = (byte) editor.keys[format]++;
			}
			byte[] record = tile == changed ? editor.record : source;
			System.arraycopy(record, address & 65535, data, editor.offsets[format], size(format));
			editor.offsets[format] += size(format);
		}
	}

	int byteSize() {
		return masks.length * Long.BYTES + data.length + palette.length * REFERENCE_BYTES
			+ (uses == null ? 0 : uses.length * Short.BYTES);
	}

	private static final class Editor {
		final TileEncoder encoder = new TileEncoder();
		final byte[] slots = new byte[TILE_SIZE];
		final byte[] record = new byte[TILE_SIZE];
		final int[] entries = new int[TILE_COUNT];
		final int[] counts = new int[BYTES + 1];
		final int[] offsets = new int[BYTES + 1];
		final int[] keys = new int[BYTES + 1];
	}
}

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

/** Each bit plane uses one box, a pair of boxes, or all 32 bits. */
final class TileEncoder {
	static final int TILE_SIZE = 32;
	static final int UNIFORM = 0;
	static final int BOX = 1;
	static final int BINARY = 2;
	static final int BOX_PAIR = 3;
	static final int TWO_BOXES = 4;
	static final int BOX_AND_PAIR = 5;
	static final int TWO_PAIRS = 6;
	static final int BOX_AND_BITS = 7;
	static final int PAIR_AND_BITS = 8;
	static final int QUAD = 9;
	static final int NIBBLES = 10;
	static final int BYTES = 11;

	private static final int[] SIZES = {0, 2, 5, 3, 4, 5, 6, 7, 8, 10, 16, 32};
	private static final int SINGLE = 1;
	private static final int PAIR = 2;
	private static final int BITS = 4;
	private final int[] masks = new int[4];
	private final int[] states = new int[4];
	private final Plane first = new Plane();
	private final Plane second = new Plane();
	private final Plane alternative = new Plane();

	static int size(int format) {
		return SIZES[format];
	}

	int encode(byte[] slots, int base, byte[] output, int offset) {
		int count = 0;
		int max = 0;
		for (int cell = 0; cell < TILE_SIZE; cell++) {
			int slot = slots[base + cell];
			max = Math.max(max, slot);
			if (count > states.length) {
				continue;
			}
			int i = 0;
			while (i < count && states[i] != slot) {
				i++;
			}
			if (i == count) {
				count++;
				if (count > states.length) {
					continue;
				}
				states[i] = slot;
				masks[i] = 0;
			}
			masks[i] |= 1 << cell;
		}
		if (count == 1) {
			output[offset] = (byte) states[0];
			return UNIFORM;
		}
		if (max >= 16) {
			System.arraycopy(slots, base, output, offset, TILE_SIZE);
			return BYTES;
		}
		if (count > states.length) {
			for (int i = 0; i < TILE_SIZE / 2; i++) {
				output[offset + i] = (byte) (slots[base + 2 * i] | slots[base + 2 * i + 1] << 4);
			}
			return NIBBLES;
		}
		if (count == 2) {
			first.encode(masks[1]);
			output[offset] = (byte) (first.mask == masks[1] ? states[0] | states[1] << 4 : states[1] | states[0] << 4);
			first.write(output, offset + 1);
			if (first.width == SINGLE) {
				return BOX;
			}
			return first.width == PAIR ? BOX_PAIR : BINARY;
		}
		return encodePlanes(count, output, offset);
	}

	private int encodePlanes(int count, byte[] output, int offset) {
		int last = count == 4 ? masks[3] : 0;
		first.encode(masks[1] | last);
		second.encode(masks[2] | last);

		// Any two of the three partitions distinguish all four states.
		Plane low = first.width <= second.width ? first : second;
		Plane high = low == first ? second : first;
		if (high.width != SINGLE) {
			alternative.encode(masks[1] | masks[2]);
			if (alternative.width < low.width) {
				high = low;
				low = alternative;
			} else if (alternative.width < high.width) {
				high = alternative;
			}
		}

		int labels = 0;
		for (int i = 0; i < count; i++) {
			int code = ((masks[i] & low.mask) != 0 ? 1 : 0) | ((masks[i] & high.mask) != 0 ? 2 : 0);
			labels |= states[i] << (code * 4);
		}
		output[offset] = (byte) labels;
		output[offset + 1] = (byte) (labels >>> 8);
		low.write(output, offset + 2);
		high.write(output, offset + 2 + low.width);
		if (high.width == BITS) {
			return low.width == BITS ? QUAD : (low.width == SINGLE ? BOX_AND_BITS : PAIR_AND_BITS);
		}
		if (high.width == PAIR) {
			return low.width == SINGLE ? BOX_AND_PAIR : TWO_PAIRS;
		}
		return TWO_BOXES;
	}

	private static final class Plane {
		private int mask;
		private int width;
		private int value;

		void encode(int bits) {
			// A complemented plane only changes the order of its palette labels.
			int count = Integer.bitCount(bits);
			mask = count > 16 || bits == 0xFFFF0000 ? ~bits : bits;
			value = TileShapes.find(mask);
			if (value >= 0) {
				width = SINGLE;
				return;
			}
			value = TileShapes.findPair(mask);
			if (value >= 0) {
				width = PAIR;
				return;
			}
			width = BITS;
			value = mask;
		}

		void write(byte[] output, int offset) {
			for (int i = 0; i < width; i++) {
				output[offset + i] = (byte) (value >>> (i * 8));
			}
		}
	}
}

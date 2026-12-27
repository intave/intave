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

import java.util.Arrays;

/** The 255 boxes of at most eight cells in a 4 x 2 x 4 tile, plus the bottom layer. */
final class TileShapes {
	private static final int[] CUTS = {
		0x0000FFFF, // Y
		0x11111111, 0x33333333, 0x77777777, // X
		0x000F000F, 0x00FF00FF, 0x0FFF0FFF // Z
	};
	private static final int[] MASKS = new int[256];
	private static final short[] BY_CORNERS = new short[32 * 32];

	static {
		Arrays.fill(BY_CORNERS, (short) -1);
		int id = 0;
		for (int height = 1; height <= 2; height++) {
			for (int depth = 1; depth <= 4; depth++) {
				for (int width = 1; width <= 4; width++) {
					if (width * height * depth > 8) {
						continue;
					}
					int mask = 0;
					for (int y = 0; y < height; y++) {
						for (int z = 0; z < depth; z++) {
							mask |= ((1 << width) - 1) << (y * 16 + z * 4);
						}
					}
					for (int y = 0; y <= 2 - height; y++) {
						for (int z = 0; z <= 4 - depth; z++) {
							for (int x = 0; x <= 4 - width; x++) {
								register(id++, mask << (y * 16 + z * 4 + x));
							}
						}
					}
				}
			}
		}
		register(id, 0xFFFF);
	}

	private TileShapes() {
	}

	private static void register(int id, int mask) {
		MASKS[id] = mask;
		BY_CORNERS[corners(mask)] = (short) id;
	}

	private static int corners(int mask) {
		return (Integer.numberOfTrailingZeros(mask) << 5) | Integer.numberOfLeadingZeros(mask);
	}

	static int mask(byte id) {
		return MASKS[id & 255];
	}

	// Two disjoint boxes can be separated by one of the tile's seven axis-aligned cuts.
	static int findPair(int mask) {
		for (int cut : CUTS) {
			int first = find(mask & cut);
			if (first >= 0) {
				int second = find(mask & ~cut);
				if (second >= 0) {
					return first | (second << 8);
				}
			}
		}
		return -1;
	}

	static int find(int mask) {
		if (mask == 0) {
			return -1;
		}
		int id = BY_CORNERS[corners(mask)];
		return id >= 0 && MASKS[id] == mask ? id : -1;
	}
}

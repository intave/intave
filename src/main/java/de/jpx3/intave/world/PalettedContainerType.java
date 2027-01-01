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

public enum PalettedContainerType {
	BLOCK_STATES(16, 4, 8),
	BIOMES(4, 1, 3),
	BIOMES_HIGH_RESOLUTION(16, 1, 8);

	private final int side, size;
	final int minimumBits, maximumLocalBits;

	PalettedContainerType(int side, int minimumBits, int maximumLocalBits) {
		this.side = side;
		this.size = side * side * side;
		this.minimumBits = minimumBits;
		this.maximumLocalBits = maximumLocalBits;
	}

	int side() {
		return side;
	}

	public int size() {
		return size;
	}

	int registryBits(int protocol) {
		// Vanilla sizes direct storage from the registry, independently of the header.
		if (this == BLOCK_STATES) {
			if (protocol < 393) {
				return 13;
			}
			if (protocol < 735) {
				return 14;
			}
			return protocol < 777 ? 15 : 16;
		}
		return protocol < 769 ? 6 : 7;
	}

	int localBits(int header, int protocol) {
		// Before single-value palettes, the client clamps a signed byte to at least four.
		if (protocol < 757 && (byte) header <= 4) {
			return 4;
		}
		if (header == 0) {
			return 0;
		}
		return header <= maximumLocalBits ? Math.max(minimumBits, header) : -1;
	}

	public static PalettedContainerType biomesForProtocol(int protocol) {
		return protocol >= 778 ? BIOMES_HIGH_RESOLUTION : BIOMES;
	}
}

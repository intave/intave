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

import java.util.Arrays;

public final class PalettedContainerFixtures {
	private PalettedContainerFixtures() {
	}

	public static PalettedContainer withValue(PalettedContainer source, int index, int registryId, int directBits) {
		int previous = source.value(index);
		if (registryId < 0) {
			throw new IllegalArgumentException("Negative registry ID");
		}
		if (previous == registryId) {
			return source;
		}

		PalettedContainerType kind = source.kind();
		int bits = source.bitsPerEntry();
		if (source.withoutPalette()) {
			int[] values = source.values();
			values[index] = registryId;
			long[] storage = PalettedContainer.pack(kind.size(), bits, values, true);
			return new PalettedContainer(kind, source.wireBits(), bits, new int[0], storage, true);
		}

		int[] palette = source.paletteIds();
		int entry = 0;
		while (entry < palette.length && palette[entry] != registryId) {
			entry++;
		}
		if (entry == palette.length) {
			if (entry == (1 << kind.maximumLocalBits)) {
				int[] values = source.values();
				values[index] = registryId;
				return PalettedContainer.withoutPalette(kind, directBits, values);
			}
			palette = Arrays.copyOf(palette, entry + 1);
			palette[entry] = registryId;
		}
		int[] indices = source.indices();
		indices[index] = entry;
		int requiredBits = Math.max(kind.minimumBits, Integer.SIZE - Integer.numberOfLeadingZeros(palette.length - 1));
		return PalettedContainer.withPalette(kind, Math.max(bits, requiredBits), palette, indices);
	}
}

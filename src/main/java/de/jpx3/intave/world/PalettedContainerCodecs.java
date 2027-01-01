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

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import io.netty.buffer.ByteBuf;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.world.PalettedContainer.storageLength;
import static de.jpx3.intave.world.PalettedContainerType.BLOCK_STATES;

final class PalettedContainerCodecs {
	private PalettedContainerCodecs() {
	}

	static StreamCodec<ByteBuf, ByteBuf, PalettedContainer> legacyCodec() {
		return StreamCodec.of(PalettedContainerCodecs::encodeLegacy, PalettedContainerCodecs::decodeLegacy);
	}

	private static void encodeLegacy(ByteBuf output, PalettedContainer value) {
		if (value.kind() != BLOCK_STATES) {
			throw new IllegalArgumentException("Expected block states");
		}
		for (int i = 0; i < value.size(); i++) {
			int id = value.value(i);
			if (id > 0xffff) {
				throw new IllegalArgumentException("Legacy block state exceeds 16 bits");
			}
			output.writeByte(id).writeByte(id >>> 8);
		}
	}

	private static PalettedContainer decodeLegacy(ByteBuf input) {
		if (input.readableBytes() < BLOCK_STATES.size() * Short.BYTES) {
			throw new IllegalArgumentException("Truncated legacy block states");
		}
		int[] ids = new int[BLOCK_STATES.size()];
		for (int i = 0; i < ids.length; i++) {
			ids[i] = input.readUnsignedByte() | input.readUnsignedByte() << 8;
		}
		return PalettedContainer.withoutPalette(BLOCK_STATES, 16, ids);
	}

	static StreamCodec<ByteBuf, ByteBuf, PalettedContainer> streamCodec(PalettedContainerType kind, int protocol, int registryBits) {
		if (registryBits < 1 || registryBits > 31) {
			throw new IllegalArgumentException("Invalid registry width");
		}
		if (protocol < 107 || kind != BLOCK_STATES && (protocol < 757 || kind != PalettedContainerType.biomesForProtocol(protocol))) {
			throw new IllegalArgumentException("Palettes are absent in this protocol");
		}
		boolean padded = protocol >= 735;
		boolean lengthPrefixed = protocol < 770;
		boolean globalLength = protocol < 393;
		return StreamCodec.of((output, value) -> {
			if (value.kind() != kind) {
				throw new IllegalArgumentException("Wrong palette kind");
			}
			int bits = value.bitsPerEntry();
			if (bits == 0 && protocol < 757) {
				// Older clients need a one-entry local palette with all indices set to zero.
				output.writeByte(kind.minimumBits);
				VARINT.encode(output, 1);
				VARINT.encode(output, value.value(0));
				int words = storageLength(kind.size(), kind.minimumBits, padded);
				VARINT.encode(output, words);
				output.writeZero(words * Long.BYTES);
				return;
			}
			int localBits = kind.localBits(value.wireBits(), protocol);
			output.writeByte(localBits == (value.withoutPalette() ? -1 : bits) ? value.wireBits() : bits);
			if (bits != 0 && (!value.withoutPalette() || globalLength)) {
				VARINT.encode(output, value.paletteSize());
			}
			for (int i = 0; i < value.paletteSize(); i++) {
				VARINT.encode(output, value.paletteId(i));
			}
			if (lengthPrefixed) {
				VARINT.encode(output, storageLength(kind.size(), bits, padded));
			}
			value.forEachPackedWord(padded, output::writeLong);
		}, input -> {
			int wireBits = input.readUnsignedByte();
			int bits = kind.localBits(wireBits, protocol);
			int[] palette;
			if (bits == 0) {
				palette = new int[]{VARINT.decode(input)};
			} else if (bits > 0) {
				int count = ByteBufStreamCodecs.count(input, Math.min(1 << bits, input.readableBytes()));
				if (count == 0) {
					throw new IllegalArgumentException("Empty local palette");
				}
				palette = new int[count];
				for (int i = 0; i < count; i++) {
					palette[i] = VARINT.decode(input);
				}
			} else {
				bits = registryBits;
				palette = new int[0];
				if (globalLength && VARINT.decode(input) != 0) {
					throw new IllegalArgumentException("Nonempty global palette");
				}
			}
			if (lengthPrefixed && !input.isReadable()) {
				throw new IllegalArgumentException("Missing packed storage length");
			}
			int declared = lengthPrefixed ? VARINT.decode(input) : -1;
			int length = storageLength(kind.size(), bits, padded);
			if (lengthPrefixed && declared != length) {
				// A negotiated biome registry can have a different size. Its width and
				// the explicit word count must agree before reading any storage.
				if (kind == BLOCK_STATES || palette.length != 0 || wireBits > 31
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
}

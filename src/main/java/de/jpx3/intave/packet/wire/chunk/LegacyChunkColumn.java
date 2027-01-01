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

package de.jpx3.intave.packet.wire.chunk;

import de.jpx3.intave.world.ChunkColumn;
import de.jpx3.intave.world.PalettedContainer;
import de.jpx3.intave.world.PalettedContainerType;
import de.jpx3.intave.world.ChunkSection;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.util.ArrayList;
import java.util.List;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.bytes;

/** 1.7 groups all low IDs, metadata, light arrays and optional high IDs by field across sections. */
final class LegacyChunkColumn {
	final int x, z, mask, addMask;
	private final int count;
	private final boolean full;

	LegacyChunkColumn(int x, int z, int mask, int addMask, boolean full) {
		if ((addMask & ~mask) != 0) throw new IllegalArgumentException("High block IDs outside section mask");
		this.x = x;
		this.z = z;
		this.mask = mask;
		this.addMask = addMask;
		this.count = Integer.bitCount(mask);
		this.full = full;
	}

	LegacyChunkColumn(int x, int z, int mask, boolean full, ChunkColumn data) {
		this(x, z, mask, highMask(mask, data), full);
	}

	private static int highMask(int mask, ChunkColumn data) {
		if (Integer.bitCount(mask) != data.sections().size()) throw new IllegalArgumentException("Incorrect section count");
		int result = 0;
		for (ChunkSection section : data.sections()) {
			PalettedContainer blocks = section.blockStates();
			for (int i = 0; i < 4096; i++) {
				if (blocks.value(i) > 4095) {
					result |= Integer.lowestOneBit(mask);
					break;
				}
			}
			mask &= mask - 1;
		}
		return result;
	}

	int length(boolean sky) {
		return count * (sky ? 10240 : 8192) + Integer.bitCount(addMask) * 2048 + (full ? 256 : 0);
	}

	ChunkColumn read(ByteBuf input, boolean sky) {
		if (count == 0 && full && !input.isReadable()) return ChunkColumn.EMPTY;
		ByteBuf ids = input.readSlice(count * 4096);
		ByteBuf meta = input.readSlice(count * 2048);
		ByteBuf light = input.readSlice(count * 2048);
		ByteBuf skyLight = input.readSlice(sky ? count * 2048 : 0);
		List<ChunkSection> sections = new ArrayList<>(count);
		for (int bits = mask; bits != 0; bits &= bits - 1) {
			boolean high = (Integer.lowestOneBit(bits) & addMask) != 0;
			int[] states = new int[4096];
			for (int i = 0; i < states.length; i += 2) {
				int variants = meta.readUnsignedByte();
				int extra = high ? input.readUnsignedByte() : 0;
				states[i] = (extra & 15) << 12 | ids.readUnsignedByte() << 4 | (variants & 15);
				states[i + 1] = (extra >>> 4) << 12 | ids.readUnsignedByte() << 4 | (variants >>> 4);
			}
			PalettedContainer blocks = PalettedContainer.withoutPalette(PalettedContainerType.BLOCK_STATES, 16, states);
			sections.add(new ChunkSection(-1, -1, blocks, null, bytes(light, 2048), sky ? bytes(skyLight, 2048) : null));
		}
		int[] biomes = new int[full ? 256 : 0];
		for (int i = 0; i < biomes.length; i++) biomes[i] = input.readUnsignedByte();
		return new ChunkColumn(sections, biomes);
	}

	void write(ByteBuf out, ChunkColumn data, boolean sky) {
		List<ChunkSection> sections = data.sections();
		for (ChunkSection section : sections) {
			PalettedContainer blocks = section.blockStates();
			for (int i = 0; i < 4096; i++) {
				int state = blocks.value(i);
				if (state > 65535) throw new IllegalArgumentException("Invalid legacy block state");
				out.writeByte(state >>> 4);
			}
		}
		for (ChunkSection section : sections) writeNibbles(out, section.blockStates(), 0);
		for (ChunkSection section : sections) {
			byte[] light = section.blockLight();
			if (light == null || section.biomes() != null || (section.skyLight() != null) != sky) {
				throw new IllegalArgumentException("Invalid legacy section");
			}
			out.writeBytes(light);
		}
		if (sky) for (ChunkSection section : sections) out.writeBytes(section.skyLight());
		int bits = mask;
		for (ChunkSection section : sections) {
			if ((Integer.lowestOneBit(bits) & addMask) != 0) writeNibbles(out, section.blockStates(), 12);
			bits &= bits - 1;
		}
		int[] biomes = data.biomeIds();
		if (biomes.length != (full ? 256 : 0) && !(mask == 0 && biomes.length == 0)) {
			throw new IllegalArgumentException("Invalid column biomes");
		}
		for (int biome : biomes) out.writeByte(biome);
	}

	private static void writeNibbles(ByteBuf out, PalettedContainer blocks, int shift) {
		for (int i = 0; i < 4096; i += 2) {
			out.writeByte((blocks.value(i) >>> shift & 15) | (blocks.value(i + 1) >>> shift) << 4);
		}
	}

	static ByteBuf inflate(byte[] compressed, int maximum) {
		// Cap the expansion at the size dictated by the headers, including optional sky light.
		byte[] result = new byte[maximum + 1];
		Inflater inflater = new Inflater();
		try {
			inflater.setInput(compressed);
			int length = 0;
			while (!inflater.finished() && length <= maximum) {
				int read = inflater.inflate(result, length, result.length - length);
				if (read == 0) break;
				length += read;
			}
			if (!inflater.finished() || length > maximum || inflater.getRemaining() != 0) {
				throw new IllegalArgumentException("Invalid compressed chunk length");
			}
			return Unpooled.wrappedBuffer(result, 0, length);
		} catch (DataFormatException e) {
			throw new IllegalArgumentException("Invalid compressed chunk", e);
		} finally {
			inflater.end();
		}
	}

	static byte[] deflate(ByteBuf raw) {
		Deflater deflater = new Deflater();
		try {
			deflater.setInput(raw.array(), raw.arrayOffset() + raw.readerIndex(), raw.readableBytes());
			deflater.finish();
			java.io.ByteArrayOutputStream result = new java.io.ByteArrayOutputStream();
			byte[] block = new byte[8192];
			while (!deflater.finished()) result.write(block, 0, deflater.deflate(block));
			return result.toByteArray();
		} finally {
			deflater.end();
		}
	}
}

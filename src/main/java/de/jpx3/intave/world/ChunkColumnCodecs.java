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

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.IntFunction;

final class ChunkColumnCodecs {
	private ChunkColumnCodecs() {
	}

	static StreamCodec<ByteBuf, ByteBuf, ChunkColumn> streamCodec(int protocol, int sectionCount, boolean fullChunk) {
		checkCount(sectionCount);
		if (protocol < 47 || protocol < 757 && sectionCount < 0) {
			throw new IllegalArgumentException("This chunk format requires a section count");
		}
		return ByteBufStreamCodecs.lengthDelimited(StreamCodec.of((output, data) -> {
			writeBody(output, data, protocol, sectionCount, fullChunk, data.skyLight());
		}, input -> {
			if (protocol >= 477 || sectionCount == 0) {
				return readBody(input, protocol, sectionCount, fullChunk, false);
			}
			// Old packets omit the sky-light flag. The wrong layout can read light or packed
			// blocks as an oversized VarInt, which throws a plain RuntimeException.
			// Accept only a single layout that consumes the entire bounded payload.
			ChunkColumn withoutSky = null, withSky = null;
			RuntimeException firstFailure = null;
			try {
				withoutSky = readBody(input.duplicate(), protocol, sectionCount, fullChunk, false);
			} catch (RuntimeException failure) {
				firstFailure = failure;
			}
			try {
				withSky = readBody(input.duplicate(), protocol, sectionCount, fullChunk, true);
			} catch (RuntimeException failure) {
				if (firstFailure != null) {
					failure.addSuppressed(firstFailure);
				}
				if (withoutSky == null) {
					throw failure;
				}
			}
			if (withoutSky != null && withSky != null) {
				throw new IllegalArgumentException("Ambiguous legacy sky-light layout");
			}
			input.skipBytes(input.readableBytes());
			return withoutSky != null ? withoutSky : withSky;
		}), ChunkColumn.MAX_BYTES);
	}

	static StreamCodec<ByteBuf, ByteBuf, ChunkColumn> legacyBulkStreamCodec(int sectionCount, boolean skyLight) {
		checkCount(sectionCount);
		if (sectionCount < 0 || sectionCount > 16) {
			throw new IllegalArgumentException("Invalid legacy section count");
		}
		int length = sectionCount * (8192 + 2048 + (skyLight ? 2048 : 0)) + 256;
		return StreamCodec.of((output, data) -> {
			if (data.biomeCount() != 256) {
				throw new IllegalArgumentException("Bulk chunks require column biomes");
			}
			writeBody(output, data, 47, sectionCount, true, skyLight);
		}, input -> {
			if (length > input.readableBytes()) {
				throw new IllegalArgumentException("Truncated bulk chunk");
			}
			return readBody(input.readSlice(length), 47, sectionCount, true, skyLight);
		});
	}

	private static ChunkColumn readBody(ByteBuf input, int protocol, int count, boolean full, boolean sky) {
		if (protocol >= 757) {
			return readSections(input, protocol, count);
		}
		if (protocol < 107 && count == 0 && full && !input.isReadable()) {
			return ChunkColumn.EMPTY; // 1.8 unload
		}
		List<ChunkSection> sections;
		if (protocol < 107) {
			sections = new ArrayList<>(count);
			List<PalettedContainer> blocks = new ArrayList<>(count);
			List<byte[]> light = new ArrayList<>(count);
			for (int i = 0; i < count; i++) {
				blocks.add(PalettedContainer.LEGACY_STREAM_CODEC.decode(input));
			}
			for (int i = 0; i < count; i++) {
				light.add(ByteBufStreamCodecs.bytes(input, 2048));
			}
			for (int i = 0; i < count; i++) {
				byte[] skyData = sky ? ByteBufStreamCodecs.bytes(input, 2048) : null;
				sections.add(new ChunkSection(-1, -1, blocks.get(i), null, light.get(i), skyData));
			}
		} else {
			sections = new ArrayList<>(count);
			StreamCodec<ByteBuf, ByteBuf, ChunkSection> codec = ChunkSection.streamCodec(protocol, sky);
			while (sections.size() < count) {
				sections.add(codec.decode(input));
			}
		}
		int[] biomes = new int[protocol < 573 && full ? 256 : 0];
		for (int i = 0; i < biomes.length; i++) {
			biomes[i] = protocol < 393 ? input.readUnsignedByte() : input.readInt();
		}
		if (input.isReadable()) {
			throw new IllegalArgumentException("Trailing chunk section bytes");
		}
		return new ChunkColumn(sections, biomes);
	}

	static ChunkColumn readSections(ByteBuf input, int protocol, int count) {
		checkCount(count);
		if (protocol < 757) {
			throw new IllegalArgumentException("Expected a chunk without a section mask");
		}
		return new ChunkColumn(readSections(input, protocol, count, ChunkSection::biomes,
			bits -> ChunkSectionCodecs.streamCodec(protocol, false, bits)));
	}

	static <T> List<T> readSections(ByteBuf input, int protocol, int count, Function<T, PalettedContainer> biomes,
			IntFunction<StreamCodec<ByteBuf, ByteBuf, T>> codec) {
		int start = input.readerIndex();
		List<T> sections = new ArrayList<>();
		RuntimeException failure = null;
		try {
			readSections(input, sections, count, codec.apply(PalettedContainerType.biomesForProtocol(protocol).registryBits(protocol)));
			if (!input.isReadable() || protocol < 770) {
				return sections;
			}
		} catch (IllegalArgumentException | IndexOutOfBoundsException malformed) {
			if (protocol < 770 || sections.size() == ChunkColumn.MAX_SECTIONS) {
				throw malformed;
			}
			failure = malformed;
		}
		// From 1.21.5 the word count is implicit. A wider biome registry can explain
		// leftover bytes even when the vanilla width produced the expected section count.
		int width = 0;
		for (T section : sections) {
			PalettedContainer palette = biomes.apply(section);
			if (palette.withoutPalette()) {
				width = palette.widerBiomeRegistryBits();
				break;
			}
		}
		if (width != 0) {
			ByteBuf retry = input.slice(start, input.writerIndex() - start);
			List<T> wider = new ArrayList<>();
			try {
				readSections(retry, wider, count, codec.apply(width));
				if (!retry.isReadable() || failure != null) {
					input.readerIndex(start + retry.readerIndex());
					return wider;
				}
			} catch (IllegalArgumentException | IndexOutOfBoundsException malformed) {
				if (failure != null) {
					failure.addSuppressed(malformed);
				}
			}
		}
		if (failure != null) {
			throw failure;
		}
		return sections;
	}

	private static <T> void readSections(ByteBuf input, List<T> sections, int count, StreamCodec<ByteBuf, ByteBuf, T> codec) {
		while (count < 0 ? input.isReadable() : sections.size() < count) {
			if (sections.size() >= ChunkColumn.MAX_SECTIONS) {
				throw new IllegalArgumentException("Too many chunk sections");
			}
			sections.add(codec.decode(input));
		}
	}

	private static void writeBody(ByteBuf output, ChunkColumn data, int protocol, int count, boolean full, boolean sky) {
		if (count >= 0 && count != data.sections().size()) {
			throw new IllegalArgumentException("Sections do not match the chunk mask");
		}
		if (protocol < 107 && count == 0 && full && data.biomeCount() == 0) {
			return;
		}
		if (data.biomeCount() != (protocol < 573 && full ? 256 : 0)) {
			throw new IllegalArgumentException("Column biomes do not match chunk format");
		}
		if (protocol < 107) {
			for (ChunkSection section : data.sections()) {
				if (section.biomes() != null) {
					throw new IllegalArgumentException("Legacy sections cannot contain biome palettes");
				}
				PalettedContainer.LEGACY_STREAM_CODEC.encode(output, section.blockStates());
			}
			for (ChunkSection section : data.sections()) {
				section.copyBlockLightTo(output);
			}
			for (ChunkSection section : data.sections()) {
				ChunkSectionCodecs.writeSkyLight(output, section, sky);
			}
		} else {
			StreamCodec<ByteBuf, ByteBuf, ChunkSection> codec = ChunkSection.streamCodec(protocol, sky);
			for (ChunkSection section : data.sections()) {
				codec.encode(output, section);
			}
		}
		for (int i = 0; i < data.biomeCount(); i++) {
			int biome = data.biomeId(i);
			if (protocol < 393) {
				if (biome > 255) {
					throw new IllegalArgumentException("Legacy biome ID exceeds one byte");
				}
				output.writeByte(biome);
			} else {
				output.writeInt(biome);
			}
		}
	}

	private static void checkCount(int count) {
		if (count < -1 || count > ChunkColumn.MAX_SECTIONS) {
			throw new IllegalArgumentException("Invalid section count");
		}
	}
}

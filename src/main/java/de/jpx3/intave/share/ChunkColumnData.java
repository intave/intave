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

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import java.util.function.IntFunction;

/**
 * Sections in ascending mask-bit order, or ascending Y from the dimension's minimum section for 1.18+.
 * The optional 256-entry biome array belongs to full chunks before 1.15.
 */
public final class ChunkColumnData {
	public static final int MAX_BYTES = 2097152;
	public static final int MAX_SECTIONS = 1024;
	public static final ChunkColumnData EMPTY = new ChunkColumnData(Collections.emptyList());
	private final List<ChunkSectionData> sections;
	private final int[] biomeIds;

	public ChunkColumnData(List<ChunkSectionData> sections) {
		this(sections, new int[0], null);
	}

	public ChunkColumnData(List<ChunkSectionData> sections, int[] biomeIds) {
		this(sections, copyBiomes(biomeIds), null);
	}

	private ChunkColumnData(List<ChunkSectionData> sections, int[] biomeIds, BitSet mask) {
		if (sections.size() > MAX_SECTIONS) {
			throw new IllegalArgumentException("Too many chunk sections");
		}
		List<ChunkSectionData> copy = new ArrayList<>(sections.size());
		int y = 0;
		for (ChunkSectionData section : sections) {
			if (mask != null) {
				y = mask.nextSetBit(y);
			}
			copy.add(section.withYSetTo(y++));
		}
		this.sections = Collections.unmodifiableList(copy);
		this.biomeIds = biomeIds;
	}

	private static int[] copyBiomes(int[] biomeIds) {
		if (biomeIds.length != 0 && biomeIds.length != 256) {
			throw new IllegalArgumentException("Expected 256 column biomes");
		}
		for (int id : biomeIds) {
			if (id < 0) {
				throw new IllegalArgumentException("Negative biome ID");
			}
		}
		return biomeIds.clone();
	}

	public ChunkColumnData withSectionMask(long... words) {
		BitSet mask = BitSet.valueOf(words);
		if (mask.cardinality() != sections.size()) {
			throw new IllegalArgumentException("Sections do not match the chunk mask");
		}
		return new ChunkColumnData(sections, biomeIds, mask);
	}

	public List<ChunkSectionData> sections() {
		return sections;
	}

	public int[] biomeIds() {
		return biomeIds.clone();
	}

	public boolean skyLight() {
		return !sections.isEmpty() && sections.get(0).skyLight() != null;
	}

	/**
	 * sectionCount is -1 for modern packets without a section mask.
	 */
	public static StreamCodec<ByteBuf, ByteBuf, ChunkColumnData> streamCodec(int protocol, int sectionCount, boolean fullChunk) {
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
			ChunkColumnData withoutSky = null, withSky = null;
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
		}), MAX_BYTES);
	}

	/**
	 * Bulk chunks supply the sky-light flag and have no per-chunk byte-length prefix.
	 */
	public static StreamCodec<ByteBuf, ByteBuf, ChunkColumnData> legacyBulkStreamCodec(int sectionCount, boolean skyLight) {
		checkCount(sectionCount);
		if (sectionCount < 0 || sectionCount > 16) {
			throw new IllegalArgumentException("Invalid legacy section count");
		}
		int length = sectionCount * (8192 + 2048 + (skyLight ? 2048 : 0)) + 256;
		return StreamCodec.of((output, data) -> {
			if (data.biomeIds.length != 256) {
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

	private static ChunkColumnData readBody(ByteBuf input, int protocol, int count, boolean full, boolean sky) {
		if (protocol >= 757) {
			return readSections(input, protocol, count);
		}
		if (protocol < 107 && count == 0 && full && !input.isReadable()) {
			return EMPTY; // 1.8 unload
		}
		List<ChunkSectionData> sections;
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
				sections.add(new ChunkSectionData(-1, -1, blocks.get(i), null, light.get(i), skyData));
			}
		} else {
			sections = new ArrayList<>(count);
			StreamCodec<ByteBuf, ByteBuf, ChunkSectionData> codec = ChunkSectionData.streamCodec(protocol, sky);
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
		return new ChunkColumnData(sections, biomes);
	}

	/** Reads a bounded 1.18+ column, leaving any bytes after the dimension's last section unread. */
	public static ChunkColumnData readSections(ByteBuf input, int protocol, int count) {
		checkCount(count);
		if (protocol < 757) {
			throw new IllegalArgumentException("Expected a chunk without a section mask");
		}
		return new ChunkColumnData(readSections(input, protocol, count, ChunkSectionData::biomes,
			bits -> ChunkSectionData.streamCodec(protocol, false, bits)));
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
			if (protocol < 770 || sections.size() == MAX_SECTIONS) {
				throw malformed;
			}
			failure = malformed;
		}
		// From 1.21.5 the word count is implicit. A wider biome registry can explain
		// leftover bytes even when the vanilla width produced the expected section count.
		int width = 0;
		for (T section : sections) {
			PalettedContainer palette = biomes.apply(section);
			if (palette.direct()) {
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
			if (sections.size() >= MAX_SECTIONS) {
				throw new IllegalArgumentException("Too many chunk sections");
			}
			sections.add(codec.decode(input));
		}
	}

	private static void writeBody(ByteBuf output, ChunkColumnData data, int protocol, int count, boolean full, boolean sky) {
		if (count >= 0 && count != data.sections.size()) {
			throw new IllegalArgumentException("Sections do not match the chunk mask");
		}
		if (protocol < 107 && count == 0 && full && data.biomeIds.length == 0) {
			return;
		}
		if (data.biomeIds.length != (protocol < 573 && full ? 256 : 0)) {
			throw new IllegalArgumentException("Column biomes do not match chunk format");
		}
		if (protocol < 107) {
			for (ChunkSectionData section : data.sections) {
				if (section.biomes() != null) {
					throw new IllegalArgumentException("Legacy sections cannot contain biome palettes");
				}
				PalettedContainer.LEGACY_STREAM_CODEC.encode(output, section.blockStates());
			}
			for (ChunkSectionData section : data.sections) {
				ChunkSectionData.writeLight(output, section.blockLight());
			}
			for (ChunkSectionData section : data.sections) {
				if (sky) {
					ChunkSectionData.writeLight(output, section.skyLight());
				} else if (section.skyLight() != null) {
					throw new IllegalArgumentException("Unexpected sky light");
				}
			}
		} else {
			StreamCodec<ByteBuf, ByteBuf, ChunkSectionData> codec = ChunkSectionData.streamCodec(protocol, sky);
			for (ChunkSectionData section : data.sections) {
				codec.encode(output, section);
			}
		}
		for (int biome : data.biomeIds) {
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
		if (count < -1 || count > MAX_SECTIONS) {
			throw new IllegalArgumentException("Invalid section count");
		}
	}
}


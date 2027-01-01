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

import de.jpx3.intave.codec.StreamCodec;
import io.netty.buffer.ByteBuf;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;

/**
 * Sections in ascending mask-bit order, or ascending Y from the dimension's minimum section for 1.18+.
 * The optional 256-entry biome array belongs to full chunks before 1.15.
 */
public final class ChunkColumn {
	public static final int MAX_BYTES = 2097152;
	public static final int MAX_SECTIONS = 1024;
	public static final ChunkColumn EMPTY = new ChunkColumn(Collections.emptyList());
	private final List<ChunkSection> sections;
	private final int[] biomeIds;

	public ChunkColumn(List<ChunkSection> sections) {
		this(sections, new int[0], null);
	}

	public ChunkColumn(List<ChunkSection> sections, int[] biomeIds) {
		this(sections, copyBiomes(biomeIds), null);
	}

	private ChunkColumn(List<ChunkSection> sections, int[] biomeIds, BitSet mask) {
		if (sections.size() > MAX_SECTIONS) {
			throw new IllegalArgumentException("Too many chunk sections");
		}
		List<ChunkSection> copy = new ArrayList<>(sections.size());
		int y = 0;
		for (ChunkSection section : sections) {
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

	public ChunkColumn withSectionMask(long... words) {
		BitSet mask = BitSet.valueOf(words);
		if (mask.cardinality() != sections.size()) {
			throw new IllegalArgumentException("Sections do not match the chunk mask");
		}
		return new ChunkColumn(sections, biomeIds, mask);
	}

	public List<ChunkSection> sections() {
		return sections;
	}

	public int[] biomeIds() {
		return biomeIds.clone();
	}

	int biomeCount() {
		return biomeIds.length;
	}

	int biomeId(int index) {
		return biomeIds[index];
	}

	public boolean skyLight() {
		return !sections.isEmpty() && sections.get(0).hasSkyLight();
	}

	/**
	 * sectionCount is -1 for modern packets without a section mask.
	 */
	public static StreamCodec<ByteBuf, ByteBuf, ChunkColumn> streamCodec(int protocol, int sectionCount, boolean fullChunk) {
		return ChunkColumnCodecs.streamCodec(protocol, sectionCount, fullChunk);
	}

	/**
	 * Bulk chunks supply the sky-light flag and have no per-chunk byte-length prefix.
	 */
	public static StreamCodec<ByteBuf, ByteBuf, ChunkColumn> legacyBulkStreamCodec(int sectionCount, boolean skyLight) {
		return ChunkColumnCodecs.legacyBulkStreamCodec(sectionCount, skyLight);
	}

	/** Reads a bounded 1.18+ column, leaving any bytes after the dimension's last section unread. */
	public static ChunkColumn readSections(ByteBuf input, int protocol, int count) {
		return ChunkColumnCodecs.readSections(input, protocol, count);
	}
}

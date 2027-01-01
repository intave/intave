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

import java.util.Objects;

/**
 * One full legacy chunk in a bulk packet.
 */
public final class PositionedChunkColumn {
	private final int x, z, sectionMask;
	private final ChunkColumn data;

	public PositionedChunkColumn(int x, int z, int sectionMask, ChunkColumn data) {
		if ((sectionMask & ~0xffff) != 0) {
			throw new IllegalArgumentException("Legacy chunk masks have 16 bits");
		}
		Objects.requireNonNull(data, "data");
		if (data.biomeCount() != 256) {
			throw new IllegalArgumentException("Bulk chunks require column biomes");
		}
		this.x = x;
		this.z = z;
		this.sectionMask = sectionMask;
		this.data = data.withSectionMask(sectionMask);
	}

	public int x() {
		return x;
	}

	public int z() {
		return z;
	}

	public int sectionMask() {
		return sectionMask;
	}

	public ChunkColumn data() {
		return data;
	}

	public static StreamCodec<ByteBuf, ByteBuf, PositionedChunkColumn> streamCodec(int x, int z, int sectionMask, boolean skyLight) {
		return ChunkColumn.legacyBulkStreamCodec(Integer.bitCount(sectionMask), skyLight).beforeAndAfter(
			data -> new PositionedChunkColumn(x, z, sectionMask, data), PositionedChunkColumn::data
		);
	}

	public static int dataLength(int sectionMask, boolean skyLight) {
		return Integer.bitCount(sectionMask & 0xffff) * (8192 + 2048 + (skyLight ? 2048 : 0)) + 256;
	}
}

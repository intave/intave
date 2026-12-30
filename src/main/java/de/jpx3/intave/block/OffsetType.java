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

package de.jpx3.intave.block;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.share.ClientMath;
import io.netty.buffer.ByteBuf;

public enum OffsetType {
	NONE(0), XZ(256), XYZ(4096);

	public static final StreamCodec<ByteBuf, ByteBuf, OffsetType> STREAM_CODEC = ByteBufStreamCodecs.enumCodec(OffsetType.class);

	private final int count;

	OffsetType(int count) {
		this.count = count;
	}

	public int count() {
		return count;
	}

	int indexAt(int blockX, int blockZ) {
		// Each axis uses four bits. Ignore height so stacked blocks stay aligned.
		int seed = (int) ClientMath.coordinateRandom(blockX, 0, blockZ);
		int x = seed & 15;
		int z = (seed >> 8) & 15;
		int y = this == XYZ ? (seed >> 4) & 15 : 0;
		return (y * 16 + z) * 16 + x;
	}
}

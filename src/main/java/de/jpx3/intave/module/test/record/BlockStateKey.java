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

package de.jpx3.intave.module.test.record;

import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import io.netty.buffer.ByteBuf;

import java.util.Objects;

public final class BlockStateKey {
	private static final BlockStateKey AIR = new BlockStateKey(Material.AIR, 0);
	private final Material type;
	private final int stateIndex;

	public static final StreamCodec<ByteBuf, ByteBuf, BlockStateKey> STREAM_CODEC = StreamCodec.compound(
		Material.STREAM_CODEC,
		BlockStateKey::type,
		ByteBufStreamCodecs.INTEGER,
		BlockStateKey::stateIndex,
		BlockStateKey::of
	);

	private BlockStateKey(
		Material type, int stateIndex
	) {
		this.type = type;
		this.stateIndex = stateIndex;
	}

	public Material type() {
		return type;
	}

	public int stateIndex() {
		return stateIndex;
	}

	@Override
	public String toString() {
		return "BlockStateKey{" +
			"type=" + type +
			", stateIndex=" + stateIndex +
			'}';
	}

	@Override
	public boolean equals(Object obj) {
		if (!(obj instanceof BlockStateKey)) {
			return false;
		}
		BlockStateKey that = (BlockStateKey) obj;
		return stateIndex == that.stateIndex && type == that.type;
	}

	@Override
	public int hashCode() {
		return Objects.hash(type, stateIndex);
	}

	public static BlockStateKey of(Material type, int stateIndex) {
		if (type == Material.AIR && stateIndex == 0) {
			return AIR;
		}
		return new BlockStateKey(Objects.requireNonNull(type, "type"), stateIndex);
	}

	public static BlockStateKey air() {
		return AIR;
	}
}

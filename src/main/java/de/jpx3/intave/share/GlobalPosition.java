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

import de.jpx3.intave.codec.StreamCodec;
import io.netty.buffer.ByteBuf;

import java.util.Objects;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.BOOLEAN;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;

public final class GlobalPosition {
	public static final StreamCodec<ByteBuf, ByteBuf, GlobalPosition> STREAM_CODEC = StreamCodec.compound(
		VARINT_STRING, (GlobalPosition p) -> p.dimension,
		BlockPosition.WIRE_STREAM_CODEC, GlobalPosition::position,
		GlobalPosition::new
	);
	public static final StreamCodec<ByteBuf, ByteBuf, GlobalPosition> OPTIONAL_STREAM_CODEC = STREAM_CODEC.optional(BOOLEAN);

	private final String dimension;
	private final BlockPosition position;

	public GlobalPosition(MinecraftKey dimension, BlockPosition position) {
		this(dimension.fullKey(), position);
	}

	private GlobalPosition(String dimension, BlockPosition position) {
		this.dimension = dimension;
		this.position = Objects.requireNonNull(position, "position");
	}

	public MinecraftKey dimension() {
		return MinecraftKey.parse(dimension);
	}

	public BlockPosition position() {
		return position;
	}
}

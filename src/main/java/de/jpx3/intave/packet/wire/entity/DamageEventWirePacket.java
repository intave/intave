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

package de.jpx3.intave.packet.wire.entity;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.immutable.DamageEventPacket;
import de.jpx3.intave.share.Position;
import io.netty.buffer.ByteBuf;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.optionalCodecOf;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_19_4;

public final class DamageEventWirePacket implements DamageEventPacket {
	private static final StreamCodec<ByteBuf, ByteBuf, Integer> SOURCE_ID =
		VARINT.beforeAndAfter(value -> value - 1, id -> id + 1);

	public static final StreamCodec<ByteBuf, ByteBuf, DamageEventWirePacket> STREAM_CODEC = StreamCodec.compound(
		VARINT, DamageEventWirePacket::entityId,
		VARINT, DamageEventWirePacket::sourceTypeId,
		SOURCE_ID, DamageEventWirePacket::sourceCauseId,
		SOURCE_ID, DamageEventWirePacket::sourceDirectId,
		optionalCodecOf(Position.STREAM_CODEC), DamageEventWirePacket::sourcePosition,
		DamageEventWirePacket::new
	);

	private final int entityId;
	private final int sourceTypeId;
	private final int sourceCauseId;
	private final int sourceDirectId;
	private final Position sourcePosition;

	public DamageEventWirePacket() {
		this(0, 0, -1, -1, null);
	}

	private DamageEventWirePacket(int entityId, int sourceTypeId, int sourceCauseId, int sourceDirectId, @Nullable Position sourcePosition) {
		this.entityId = entityId;
		this.sourceTypeId = sourceTypeId;
		this.sourceCauseId = sourceCauseId;
		this.sourceDirectId = sourceDirectId;
		this.sourcePosition = sourcePosition;
	}

	@Override
	public int entityId() {
		return entityId;
	}

	@Override
	public int sourceTypeId() {
		return sourceTypeId;
	}

	@Override
	public int sourceCauseId() {
		return sourceCauseId;
	}

	@Override
	public int sourceDirectId() {
		return sourceDirectId;
	}

	@Override
	public @Nullable Position sourcePosition() {
		return sourcePosition;
	}

	@Override
	public boolean appliesTo(int protocolVersion) {
		return protocolVersion >= VER_1_19_4;
	}
}

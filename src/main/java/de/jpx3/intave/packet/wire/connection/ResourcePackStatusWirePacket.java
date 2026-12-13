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

package de.jpx3.intave.packet.wire.connection;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.immutable.ResourcePackStatusPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

import java.util.UUID;

public final class ResourcePackStatusWirePacket extends AbstractMutable implements ResourcePackStatusPacket {
	public static final StreamCodec<ByteBuf, ByteBuf, ResourcePackStatusWirePacket> STREAM_CODEC =
		StreamCodec.compound(
			ByteBufStreamCodecs.UUID, ResourcePackStatusWirePacket::id,
			ByteBufStreamCodecs.VARINT, ResourcePackStatusWirePacket::action,
			ResourcePackStatusWirePacket::new
		);

	private final UUID id;
	private final int action;

	public ResourcePackStatusWirePacket() {
		this(new UUID(0L, 0L), INVALID_URL);
	}

	public ResourcePackStatusWirePacket(UUID id, int action) {
		this.id = id;
		this.action = action;
	}

	@Override
	public UUID id() {
		return this.id;
	}

	@Override
	public int action() {
		return this.action;
	}

	@Override
	public boolean appliesTo(int protocolVersion) {
		return protocolVersion >= 765;
	}
}

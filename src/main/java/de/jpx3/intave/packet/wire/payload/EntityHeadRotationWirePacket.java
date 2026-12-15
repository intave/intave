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

package de.jpx3.intave.packet.wire.payload;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.PacketType;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

public final class EntityHeadRotationWirePacket extends PassthroughWirePacket {
	public static final StreamCodec<ByteBuf, ByteBuf, EntityHeadRotationWirePacket> STREAM_CODEC =
		PAYLOAD.beforeAndAfter(EntityHeadRotationWirePacket::new, packet -> packet.payload);

	public EntityHeadRotationWirePacket() {}

	public static EntityHeadRotationWirePacket of(int protocol, int entityId, byte yaw) {
		ByteBuf buffer = Unpooled.buffer(6);
		try {
			if (protocol == 5) buffer.writeInt(entityId);
			else ByteBufStreamCodecs.VARINT.encode(buffer, entityId);
			buffer.writeByte(yaw);
			return STREAM_CODEC.decode(buffer);
		} finally {
			buffer.release();
		}
	}

	private EntityHeadRotationWirePacket(byte[] payload) {
		super(payload);
	}

	@Override
	public PacketType type() {
		return PacketType.Server.ENTITY_HEAD_ROTATION;
	}

	@Override
	public boolean appliesTo(int protocol) {
		return protocol == 5 || protocol >= 47;
	}
}

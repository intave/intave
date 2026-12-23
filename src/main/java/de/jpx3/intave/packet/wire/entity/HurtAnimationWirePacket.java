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

import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.immutable.HurtAnimationPacket;
import io.netty.buffer.ByteBuf;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.FLOAT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_19_4;

public final class HurtAnimationWirePacket implements HurtAnimationPacket {
	public static final StreamCodec<ByteBuf, ByteBuf, HurtAnimationWirePacket> STREAM_CODEC = StreamCodec.compound(
		VARINT, HurtAnimationWirePacket::entityId,
		FLOAT, HurtAnimationWirePacket::yaw,
		HurtAnimationWirePacket::new
	);

	private final int entityId;
	private final float yaw;

	public HurtAnimationWirePacket() {
		this(0, 0);
	}

	private HurtAnimationWirePacket(int entityId, float yaw) {
		this.entityId = entityId;
		this.yaw = yaw;
	}

	public static Packet of(int protocol, int entityId, float yaw) {
		if (protocol < VER_1_19_4) {
			return new EntityStatusWirePacket(entityId, (byte) 2);
		}
		return new HurtAnimationWirePacket(entityId, yaw);
	}

	@Override
	public int entityId() {
		return entityId;
	}

	@Override
	public float yaw() {
		return yaw;
	}

	@Override
	public boolean appliesTo(int protocol) {
		return protocol >= VER_1_19_4;
	}
}

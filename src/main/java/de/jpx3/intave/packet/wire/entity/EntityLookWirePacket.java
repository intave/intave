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
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.EntityLookPacket;
import de.jpx3.intave.packet.contract.immutable.Rotated;
import de.jpx3.intave.packet.contract.mutable.MutableSingleEntityAddressed;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.share.Rotation;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.*;

public final class EntityLookWirePacket {
	private EntityLookWirePacket() {
	}

	public static byte packRadians(double radians) {
		return (byte) Math.round(radians * (128.0 / Math.PI));
	}

	public static EntityLookPacket of(int protocol, int entityId, byte yaw, byte pitch, boolean onGround) {
		Base packet = WirePackets.createPlayPacket(PacketType.Server.ENTITY_LOOK, protocol);
		packet.entityId = entityId;
		packet.yaw = yaw;
		packet.pitch = pitch;
		packet.onGround = onGround;
		return packet;
	}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.asList(Protocol5.class, Protocol47.class, Protocol777.class));
	}

	static abstract class Base extends AbstractMutable implements EntityLookPacket, MutableSingleEntityAddressed, Rotated, EntityPositionPath.Grounded {
		private int entityId;
		byte yaw, pitch;
		boolean onGround;

		@Override
		public boolean onGround() {
			return onGround;
		}

		Base(int entityId, byte yaw, byte pitch, boolean onGround) {
			this.entityId = entityId;
			this.yaw = yaw;
			this.pitch = pitch;
			this.onGround = onGround;
		}

		@Override
		public int entityId() {
			return entityId;
		}

		@Override
		public void setEntityId(int value) {
			markMutated();
			entityId = value;
		}

		@Override
		public int stepCount() {
			return 0;
		}

		@Override
		public RawVector3d delta(int index) {
			throw new IndexOutOfBoundsException("Look packets have no movement steps");
		}

		@Override
		public Rotation rotation() {
			return EntityPositionPath.unpackRotation(yaw, pitch);
		}
	}

	static final class Protocol5 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC = StreamCodec.compound(
			INTEGER, Protocol5::entityId, BYTE, p -> p.yaw, BYTE, p -> p.pitch,
			(id, yaw, pitch) -> new Protocol5(id, yaw, pitch, false)
		);

		Protocol5() {
			this(0, (byte) 0, (byte) 0, false);
		}

		Protocol5(int entityId, byte yaw, byte pitch, boolean onGround) {
			super(entityId, yaw, pitch, onGround);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion == 5;
		}
	}

	static final class Protocol47 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC = StreamCodec.compound(
			VARINT, Protocol47::entityId, BYTE, p -> p.yaw, BYTE, p -> p.pitch, BOOLEAN, p -> p.onGround,
			Protocol47::new
		);

		Protocol47() {
			this(0, (byte) 0, (byte) 0, false);
		}

		Protocol47(int entityId, byte yaw, byte pitch, boolean onGround) {
			super(entityId, yaw, pitch, onGround);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 47 && protocolVersion < 777;
		}
	}

	static final class Protocol777 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol777> STREAM_CODEC = StreamCodec.compound(
			VARINT, Protocol777::entityId, BOOLEAN, p -> p.onGround, BYTE, p -> p.yaw, BYTE, p -> p.pitch,
			Protocol777::new
		);

		Protocol777() {
			this(0, false, (byte) 0, (byte) 0);
		}

		Protocol777(int entityId, boolean onGround, byte yaw, byte pitch) {
			super(entityId, yaw, pitch, onGround);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 777;
		}
	}
}

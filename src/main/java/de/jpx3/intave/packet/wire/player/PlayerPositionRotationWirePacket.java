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

package de.jpx3.intave.packet.wire.player;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerPositionLookPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.Rotation;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class PlayerPositionRotationWirePacket {
	private PlayerPositionRotationWirePacket() {
	}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.<Class<?>>asList(
			Protocol5.class, Protocol47.class,
			Protocol768.class
		));
	}

	static abstract class Base extends AbstractMutable implements MutablePlayerPositionLookPacket {
		protected Position position = new Position();
		protected Rotation rotation = new Rotation(0, 0);
		protected int flags;

		protected Base() {
			this(new Position(), new Rotation(0, 0), 0);
		}

		protected Base(Position position, Rotation rotation, int flags) {
			this.position = position;
			this.rotation = rotation;
			this.flags = flags;
		}

		@Override
		public Position position() {
			if (position != null && !position.isImmutable()) markMutated();
			return this.position;
		}

		@Override
		public void setPosition(Position value) {
			markMutated();
			this.position = value;
		}

		@Override
		public boolean hasRotation() {
			return rotation != null;
		}

		@Override
		public Rotation rotation() {
			return new Rotation(rotation.yaw(), rotation.pitch());
		}

		@Override
		public Rotation mutableRotation() {
			markMutated();
			return rotation;
		}

		@Override
		public void setRotation(Rotation value) {
			markMutated();
			this.rotation = value;
		}

		@Override
		public boolean isVehicleMove() {
			return false;
		}

		@Override
		public Boolean onGround() {
			return (flags & 1) != 0;
		}

		@Override
		public abstract Boolean horizontalCollision();

		@Override
		public void setOnGround(boolean value) {
			markMutated();
			flags = value ? flags | 1 : flags & ~1;
		}

		@Override
		public abstract void setHorizontalCollision(boolean value);

		public int flags() {
			return flags;
		}
	}

	static final class Protocol5 extends Protocol47 {
		private double stanceOffset = 1.62F;

		public static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC = StreamCodec.of(
			(output, packet) -> {
				Position position = packet.position;
				output.writeDouble(position.getX()).writeDouble(position.getY());
				output.writeDouble(position.getY() + packet.stanceOffset).writeDouble(position.getZ());
				Rotation.STREAM_CODEC.encode(output, packet.rotation);
				output.writeByte(packet.flags);
			}, input -> {
				Protocol5 packet = new Protocol5();
				double x = input.readDouble(), y = input.readDouble();
				packet.stanceOffset = input.readDouble() - y;
				packet.position = new Position(x, y, input.readDouble());
				packet.rotation = Rotation.STREAM_CODEC.decode(input);
				packet.flags = input.readUnsignedByte();
				return packet;
			});

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion == 5;
		}
	}

	static class Protocol47 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC =
			StreamCodec.compound(
				Position.STREAM_CODEC, Base::position,
				Rotation.STREAM_CODEC, Base::rotation,
				ByteBufStreamCodecs.UNSIGNED_BYTE, Base::flags,
				Protocol47::new
			);

		public Protocol47() {
			super();
		}

		public Protocol47(
			Position position, Rotation rotation, int flags) {
			super(position, rotation, flags);
		}

		@Override
		public Boolean horizontalCollision() {
			return null;
		}

		@Override
		public void setHorizontalCollision(boolean value) {
			markMutated();
			throw new IllegalStateException("No horizontal collision flag before 1.21.2");
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 47 && protocolVersion < 768;
		}
	}

	static final class Protocol768 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol768> STREAM_CODEC =
			StreamCodec.compound(
				Position.STREAM_CODEC, Protocol768::position,
				Rotation.STREAM_CODEC, Protocol768::rotation,
				ByteBufStreamCodecs.UNSIGNED_BYTE, Protocol768::flags,
				Protocol768::new
			);

		public Protocol768() {
			super();
		}

		public Protocol768(Position position, Rotation rotation, int flags) {
			super(position, rotation, flags);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 768;
		}

		@Override
		public Boolean horizontalCollision() {
			return (flags & 2) != 0;
		}

		@Override
		public void setHorizontalCollision(boolean value) {
			markMutated();
			flags = value ? flags | 2 : flags & ~2;
		}
	}
}

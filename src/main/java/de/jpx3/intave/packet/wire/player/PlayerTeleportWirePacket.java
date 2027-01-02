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
import de.jpx3.intave.packet.contract.mutable.MutablePlayerTeleportPacket;
import de.jpx3.intave.packet.wire.AbstractPositionedWirePacket;
import de.jpx3.intave.share.*;
import io.netty.buffer.ByteBuf;

import java.util.*;

public final class PlayerTeleportWirePacket {
	private PlayerTeleportWirePacket() {
	}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.<Class<?>>asList(
			Protocol5.class, Protocol47.class,
			Protocol107.class,
			Protocol755.class,
			Protocol762.class,
			Protocol768.class
		));
	}

	static abstract class Base extends AbstractPositionedWirePacket implements MutablePlayerTeleportPacket {
		protected Rotation rotation;
		protected Set<Relative> flags;
		protected Motion motion;

		protected Base() {
			this(new Position(), new Rotation(0, 0), EnumSet.noneOf(Relative.class));
		}

		protected Base(
			Position position, Rotation rotation, Set<Relative> flags) {
			super(position);
			this.rotation = rotation;
			this.flags = flags;
		}

		@Override
		public Teleport copyTeleport(long sequence) {
			return Teleport.of(sequence, teleportId(),
				new PositionMoveRotation(position, motion == null ? Motion.newEmpty() : motion, rotation),
				flags, null, true);
		}

		@Override
		public void setTeleport(Teleport teleport) {
			setPosition(teleport.change().position());
			setRotation(teleport.change().rotation());
			Set<Relative> wireFlags = EnumSet.noneOf(Relative.class);
			wireFlags.addAll(teleport.relativeSet());
			if (motion == null) {
				wireFlags.removeAll(Relative.RELATIVE_MOTION);
			} else {
				setMotion(teleport.change().motion());
			}
			setFlags(wireFlags);
			teleport.id().ifPresent(this::setTeleportId);
		}

		@Override
		public Mode motionMode() {
			return Mode.OVERRIDE;
		}

		@Override
		public Rotation rotation() {
			return rotation.copy();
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
		public Set<Relative> copyFlags() {
			Set<Relative> copy = EnumSet.noneOf(Relative.class);
			copy.addAll(flags);
			return copy;
		}

		@Override
		public Set<Relative> flags() {
			markMutated();
			return this.flags;
		}

		@Override
		public void setFlags(Set<Relative> value) {
			markMutated();
			this.flags = value;
		}

		@Override
		public abstract OptionalInt teleportId();

		@Override
		public abstract void setTeleportId(int value);

		@Override
		public boolean hasMotion() {
			return motion != null;
		}

		@Override
		public Motion copyMotion() {
			return motion == null ? null : motion.copy();
		}

		@Override
		public Motion motion() {
			return null;
		}

		@Override
		public void setMotion(Motion value) {
			markMutated();
			throw new IllegalStateException("No motion before 1.21.2");
		}
	}

	static final class Protocol5 extends Protocol47 {
		// 1.7 server corrections carry eye Y and a ground flag, with no relative axes.
		private static final double EYE_HEIGHT = 1.62F;
		private boolean onGround;

		public static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC = StreamCodec.of(
			(output, packet) -> {
				if (!packet.flags.isEmpty()) throw new IllegalArgumentException("1.7 requires an absolute teleport");
				Position position = packet.position;
				output.writeDouble(position.getX()).writeDouble(position.getY() + EYE_HEIGHT).writeDouble(position.getZ());
				Rotation.STREAM_CODEC.encode(output, packet.rotation);
				output.writeBoolean(packet.onGround);
			}, input -> {
				Protocol5 packet = new Protocol5();
				packet.position = new Position(input.readDouble(), input.readDouble() - EYE_HEIGHT, input.readDouble());
				packet.rotation = Rotation.STREAM_CODEC.decode(input);
				packet.onGround = input.readBoolean();
				return packet;
			});

		@Override
		public Teleport copyTeleport(long sequence) {
			Teleport teleport = super.copyTeleport(sequence);
			teleport.setSimulatedOnGround(onGround);
			return teleport;
		}

		@Override
		public void setTeleport(Teleport teleport) {
			super.setTeleport(teleport);
			onGround = Boolean.TRUE.equals(teleport.simulatedOnGround());
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion == 5;
		}
	}

	static class Protocol47 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC =
			StreamCodec.compound(
				Position.STREAM_CODEC, Protocol47::position,
				Rotation.STREAM_CODEC, packet -> packet.rotation,
				Relative.LEGACY_FLAGS_STREAM_CODEC, packet -> packet.flags,
				Protocol47::new
			);

		public Protocol47() {
			super();
		}

		public Protocol47(
			Position position, Rotation rotation, Set<Relative> flags) {
			super(position, rotation, flags);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 47 && protocolVersion < 107;
		}

		@Override
		public OptionalInt teleportId() {
			return OptionalInt.empty();
		}

		@Override
		public void setTeleportId(int value) {
			markMutated();
			throw new IllegalStateException("No teleport ID before 1.9");
		}
	}

	static class Protocol107 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol107> STREAM_CODEC =
			StreamCodec.compound(
				Position.STREAM_CODEC, Base::position,
				Rotation.STREAM_CODEC, packet -> packet.rotation,
				Relative.LEGACY_FLAGS_STREAM_CODEC, packet -> packet.flags,
				ByteBufStreamCodecs.VARINT, Protocol107::teleportIdValue,
				Protocol107::new
			);

		protected int teleportId;

		public Protocol107() {
			this(new Position(), new Rotation(0, 0), EnumSet.noneOf(Relative.class), 0);
		}

		public Protocol107(
			Position position, Rotation rotation, Set<Relative> flags, int teleportId) {
			super(position, rotation, flags);
			this.teleportId = teleportId;
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 107 && protocolVersion < 755;
		}

		@Override
		public OptionalInt teleportId() {
			return OptionalInt.of(teleportId);
		}

		@Override
		public void setTeleportId(int value) {
			markMutated();
			teleportId = value;
		}

		public int teleportIdValue() {
			return teleportId;
		}
	}

	static class Protocol755 extends PlayerTeleportWirePacket.Protocol107 {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol755> STREAM_CODEC =
			StreamCodec.compound(
				Position.STREAM_CODEC, Base::position,
				Rotation.STREAM_CODEC, packet -> packet.rotation,
				Relative.LEGACY_FLAGS_STREAM_CODEC, packet -> packet.flags,
				ByteBufStreamCodecs.VARINT, PlayerTeleportWirePacket.Protocol107::teleportIdValue,
				ByteBufStreamCodecs.BOOLEAN, Protocol755::dismount,
				Protocol755::new
			);

		protected boolean dismount;

		public Protocol755() {
			this(new Position(), new Rotation(0, 0), EnumSet.noneOf(Relative.class), 0, false);
		}

		public Protocol755(
			Position position,
			Rotation rotation,
			Set<Relative> flags,
			int teleportId,
			boolean dismount) {
			super(position, rotation, flags, teleportId);
			this.dismount = dismount;
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 755 && protocolVersion < 762;
		}

		public boolean dismount() {
			return dismount;
		}
	}

	static class Protocol762 extends PlayerTeleportWirePacket.Protocol107 {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol762> STREAM_CODEC =
			StreamCodec.compound(
				Position.STREAM_CODEC, Base::position,
				Rotation.STREAM_CODEC, packet -> packet.rotation,
				Relative.LEGACY_FLAGS_STREAM_CODEC, packet -> packet.flags,
				ByteBufStreamCodecs.VARINT, PlayerTeleportWirePacket.Protocol107::teleportIdValue,
				Protocol762::new
			);

		public Protocol762() {
			this(new Position(), new Rotation(0, 0), EnumSet.noneOf(Relative.class), 0);
		}

		public Protocol762(
			Position position, Rotation rotation, Set<Relative> flags, int teleportId) {
			super(position, rotation, flags, teleportId);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 762 && protocolVersion < 768;
		}
	}

	static class Protocol768 extends PlayerTeleportWirePacket.Protocol107 {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol768> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.VARINT, PlayerTeleportWirePacket.Protocol107::teleportIdValue,
				Position.STREAM_CODEC, Base::position,
				Motion.STREAM_CODEC, packet -> packet.motion,
				Rotation.STREAM_CODEC, packet -> packet.rotation,
				Relative.FLAGS_STREAM_CODEC, packet -> packet.flags,
				Protocol768::new
			);

		public Protocol768() {
			this(
				0,
				new Position(),
				new Motion(0, 0, 0),
				new Rotation(0, 0),
				EnumSet.noneOf(Relative.class));
		}

		public Protocol768(
			int teleportId,
			Position position,
			Motion motion,
			Rotation rotation,
			Set<Relative> flags
		) {
			super(position, rotation, flags, teleportId);
			this.motion = motion;
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 768;
		}

		@Override
		public OptionalInt teleportId() {
			return OptionalInt.of(teleportId);
		}

		@Override
		public void setTeleportId(int value) {
			markMutated();
			teleportId = value;
		}

		@Override
		public Mode motionMode() {
			return flags.contains(Relative.ROTATE_DELTA) ? Mode.ADDITIVE : Mode.OVERRIDE;
		}

		@Override
		public Motion motion() {
			markMutated();
			return motion;
		}

		@Override
		public void setMotion(Motion value) {
			markMutated();
			motion = value;
		}
	}
}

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

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.mutable.MutableEntityPositionSyncPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.Rotation;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.UnaryOperator;

public final class EntityPositionSyncWirePacket {
	private EntityPositionSyncWirePacket() {
	}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.<Class<?>>asList(
			Protocol768.class,
			Protocol777.class,
			Protocol778.class
		));
	}

	static final class Protocol768 extends EntityPositionWirePacket.Base implements MutableEntityPositionSyncPacket, EntityPositionPath.Grounded {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol768> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.VARINT, EntityPositionWirePacket.Base::entityId,
				Position.STREAM_CODEC, EntityPositionWirePacket.Base::position,
				Motion.STREAM_CODEC, packet -> packet.motion,
				Rotation.STREAM_CODEC, packet -> packet.rotation,
				ByteBufStreamCodecs.BOOLEAN, EntityPositionWirePacket.Base::onGround,
				Protocol768::new
			);

		private Motion motion;

		public Protocol768() {
			this(0, new Position(), Motion.newEmpty(), Rotation.zero(), false);
		}

		public Protocol768(
			int entityId, Position position, Motion motion, Rotation rotation, boolean onGround
		) {
			super(entityId, position, rotation, onGround);
			this.motion = motion;
		}

		public Motion motion() {
			markMutated();
			return motion;
		}

		public void setMotion(Motion value) {
			markMutated();
			motion = value;
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 768 && protocolVersion < 777;
		}
	}

	static abstract class PathSync extends AbstractMutable implements MutableEntityPositionSyncPacket, EntityPositionPath.AbsoluteMovement, EntityPositionPath.Grounded {
		private int entityId;
		protected EntityPositionPath path;
		protected Rotation rotation;
		private boolean onGround;

		PathSync() {
			this(0, EntityPositionPath.linear(new Position()), Rotation.zero(), false);
		}

		PathSync(int entityId, EntityPositionPath path, Rotation rotation, boolean onGround) {
			this.entityId = entityId;
			this.path = path;
			this.rotation = rotation;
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
		public Position position() {
			return path.endPosition().immutable();
		}

		@Override
		public Position mutablePosition() {
			Position end = path.endPosition();
			if (end.isImmutable()) {
				setPosition(end.mutable());
			} else {
				markMutated();
			}
			return path.endPosition();
		}

		@Override
		public Position absolutePosition(Position base) {
			return path.endPosition().immutable();
		}

		@Override
		public void setPosition(Position value) {
			markMutated();
			path = path.withEndPosition(value);
		}

		public EntityPositionPath path() {
			if (path != null) {
				for (EntityPositionPath.Step step : path.steps()) {
					if (!step.position().isImmutable()) {
						markMutated();
						break;
					}
				}
			}
			return path;
		}

		@Override
		public EntityPositionPath copyPath() {
			return path.immutable();
		}

		@Override
		public UnaryOperator<Rotation> copyRotationUpdate() {
			Rotation value = rotation.copy();
			return ignored -> value;
		}

		public void setPath(EntityPositionPath value) {
			markMutated();
			path = value;
		}

		public Rotation rotation() {
			markMutated();
			return rotation;
		}

		public void setRotation(Rotation value) {
			markMutated();
			rotation = value;
		}

		public boolean onGround() {
			return onGround;
		}

		public void setOnGround(boolean value) {
			markMutated();
			onGround = value;
		}
	}

	static final class Protocol777 extends PathSync {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol777> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.VARINT, Protocol777::entityId,
				EntityPositionPath.STREAM_CODEC, packet -> packet.path,
				Rotation.STREAM_CODEC, packet -> packet.rotation,
				ByteBufStreamCodecs.BOOLEAN, Protocol777::onGround,
				Protocol777::new
			);

		Protocol777() {}

		Protocol777(int entityId, EntityPositionPath path, Rotation rotation, boolean onGround) {
			super(entityId, path, rotation, onGround);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion == 777;
		}
	}

	static final class Protocol778 extends PathSync {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol778> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.VARINT, Protocol778::entityId,
				EntityPositionPath.STREAM_CODEC_778, packet -> packet.path,
				Rotation.STREAM_CODEC, packet -> packet.rotation,
				ByteBufStreamCodecs.FLOAT, packet -> packet.headYaw,
				ByteBufStreamCodecs.BOOLEAN, Protocol778::onGround,
				Protocol778::new
			);

		private final float headYaw;

		Protocol778() {
			headYaw = 0.0F;
		}

		Protocol778(int entityId, EntityPositionPath path, Rotation rotation, float headYaw, boolean onGround) {
			super(entityId, path, rotation, onGround);
			this.headYaw = headYaw;
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 778;
		}
	}
}

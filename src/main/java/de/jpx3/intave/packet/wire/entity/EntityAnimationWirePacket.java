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
import de.jpx3.intave.packet.contract.mutable.MutableEntityAnimationPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.EntityAnimation;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class EntityAnimationWirePacket {
	private EntityAnimationWirePacket() {
	}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.<Class<?>>asList(Protocol5.class, Protocol777.class));
	}

	abstract static class Base extends AbstractMutable implements MutableEntityAnimationPacket {
		private final List<EntityAnimation> animations;
		private int entityId;
		private int actionId;

		Base(List<EntityAnimation> animations, int entityId, int actionId) {
			this.animations = animations;
			this.entityId = entityId;
			this.actionId = actionId;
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

		int actionId() {
			return actionId;
		}

		@Override
		public EntityAnimation animation() {
			return actionId < animations.size() ? animations.get(actionId) : null;
		}

		@Override
		public void setAnimation(EntityAnimation value) {
			int id = animations.indexOf(value);
			if (id < 0) throw new IllegalArgumentException("Unsupported entity animation: " + value);
			markMutated();
			actionId = id;
		}
	}

	static final class Protocol5 extends Base {
		private static final List<EntityAnimation> ANIMATIONS = Arrays.asList(EntityAnimation.values());
		static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC = StreamCodec.compound(
			ByteBufStreamCodecs.VARINT, Protocol5::entityId,
			ByteBufStreamCodecs.UNSIGNED_BYTE, Protocol5::actionId,
			Protocol5::new
		);

		Protocol5() {
			this(0, 0);
		}

		Protocol5(int entityId, int actionId) {
			super(ANIMATIONS, entityId, actionId);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return (protocolVersion == 5 || protocolVersion >= 47) && protocolVersion < 777;
		}
	}

	static final class Protocol777 extends Base {
		private static final List<EntityAnimation> ANIMATIONS = Arrays.asList(
			EntityAnimation.WAKEUP, EntityAnimation.CRIT, EntityAnimation.CRIT_MAGIC
		);
		static final StreamCodec<ByteBuf, ByteBuf, Protocol777> STREAM_CODEC = StreamCodec.compound(
			ByteBufStreamCodecs.VARINT, Protocol777::entityId,
			ByteBufStreamCodecs.UNSIGNED_BYTE, Protocol777::actionId,
			Protocol777::new
		);

		Protocol777() {
			this(0, 0);
		}

		Protocol777(int entityId, int actionId) {
			super(ANIMATIONS, entityId, actionId);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 777;
		}
	}
}

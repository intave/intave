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
import de.jpx3.intave.packet.contract.mutable.MutableRemoveEntityEffectPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.MinecraftKey;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class RemoveEntityEffectWirePacket {
	private RemoveEntityEffectWirePacket() {
	}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.<Class<?>>asList(Protocol5.class, Protocol47.class, Protocol758.class, Protocol764.class, Protocol778.class));
	}

	static abstract class Base extends AbstractMutable implements MutableRemoveEntityEffectPacket {
		static final EffectTypeRegistry LEGACY = EffectTypeRegistry.LEGACY.forRemovals();
		static final EffectTypeRegistry MODERN = EffectTypeRegistry.MODERN.forRemovals();
		static final EffectTypeRegistry V26_4 = EffectTypeRegistry.V26_4.forRemovals();

		private int entityId;
		private MinecraftKey effectType;

		Base() {
			this(0, MinecraftKey.withDefaultNamespace("speed"));
		}

		Base(int entityId, MinecraftKey effectType) {
			this.entityId = entityId;
			this.effectType = Objects.requireNonNull(effectType);
		}

		@Override
		public int entityId() {
			return entityId;
		}

		@Override
		public void setEntityId(int entityId) {
			markMutated();
			this.entityId = entityId;
		}

		@Override
		public MinecraftKey effectType() {
			return effectType;
		}

		@Override
		public void setEffectType(MinecraftKey effectType) {
			markMutated();
			this.effectType = Objects.requireNonNull(effectType);
		}
	}

	static final class Protocol5 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC = StreamCodec.compound(
			ByteBufStreamCodecs.INTEGER, Protocol5::entityId,
			LEGACY.codec(ByteBufStreamCodecs.UNSIGNED_BYTE), Protocol5::effectType,
			Protocol5::new
		);

		public Protocol5() {
		}

		Protocol5(int entityId, MinecraftKey effectType) {
			super(entityId, effectType);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion == 5;
		}
	}

	static final class Protocol47 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC = StreamCodec.compound(
			ByteBufStreamCodecs.VARINT, Protocol47::entityId,
			LEGACY.codec(ByteBufStreamCodecs.UNSIGNED_BYTE), Protocol47::effectType,
			Protocol47::new
		);

		public Protocol47() {
		}

		Protocol47(int entityId, MinecraftKey effectType) {
			super(entityId, effectType);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 47 && protocolVersion < 758;
		}
	}

	static final class Protocol758 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol758> STREAM_CODEC = StreamCodec.compound(
			ByteBufStreamCodecs.VARINT, Protocol758::entityId,
			LEGACY.codec(ByteBufStreamCodecs.VARINT), Protocol758::effectType,
			Protocol758::new
		);

		public Protocol758() {
		}

		Protocol758(int entityId, MinecraftKey effectType) {
			super(entityId, effectType);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 758 && protocolVersion < 764;
		}
	}

	static final class Protocol764 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol764> STREAM_CODEC = StreamCodec.compound(
			ByteBufStreamCodecs.VARINT, Protocol764::entityId,
			MODERN.codec(ByteBufStreamCodecs.VARINT), Protocol764::effectType,
			Protocol764::new
		);

		public Protocol764() {
		}

		Protocol764(int entityId, MinecraftKey effectType) {
			super(entityId, effectType);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 764 && protocolVersion < 778;
		}
	}

	static final class Protocol778 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol778> STREAM_CODEC = StreamCodec.compound(
			ByteBufStreamCodecs.VARINT, Protocol778::entityId,
			V26_4.codec(ByteBufStreamCodecs.VARINT), Protocol778::effectType,
			Protocol778::new
		);

		public Protocol778() {
		}

		Protocol778(int entityId, MinecraftKey effectType) {
			super(entityId, effectType);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 778;
		}
	}
}

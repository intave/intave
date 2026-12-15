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
import de.jpx3.intave.packet.contract.mutable.MutableUpdateHealthPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

public final class UpdateHealthWirePacket {
	private UpdateHealthWirePacket() {}

	public static java.util.List<Class<?>> registeredClasses() {
		return java.util.Arrays.asList(Protocol5.class, Protocol47.class);
	}

	static abstract class Base extends AbstractMutable implements MutableUpdateHealthPacket {
		protected float health;
		protected int foodLevel;
		protected float saturation;

		Base() {
			this(20, 20, 5);
		}

		Base(float health, int foodLevel, float saturation) {
			this.health = health;
			this.foodLevel = foodLevel;
			this.saturation = saturation;
		}

		@Override
		public float health() {
			return this.health;
		}

		@Override
		public void setHealth(float value) {
			markMutated();
			this.health = value;
		}

		@Override
		public int foodLevel() {
			return this.foodLevel;
		}

		@Override
		public void setFoodLevel(int value) {
			markMutated();
			this.foodLevel = value;
		}

		@Override
		public float saturation() {
			return this.saturation;
		}

		@Override
		public void setSaturation(float value) {
			markMutated();
			this.saturation = value;
		}
	}

	static final class Protocol5 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.FLOAT, Protocol5::health,
				ByteBufStreamCodecs.SIGNED_SHORT, Protocol5::foodLevel,
				ByteBufStreamCodecs.FLOAT, Protocol5::saturation,
				Protocol5::new
			);

		Protocol5() {}

		Protocol5(float health, int foodLevel, float saturation) {
			super(health, foodLevel, saturation);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion == 5;
		}
	}

	static final class Protocol47 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.FLOAT, Protocol47::health,
				ByteBufStreamCodecs.VARINT, Protocol47::foodLevel,
				ByteBufStreamCodecs.FLOAT, Protocol47::saturation,
				Protocol47::new
			);

		Protocol47() {}

		Protocol47(float health, int foodLevel, float saturation) {
			super(health, foodLevel, saturation);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 47;
		}
	}
}

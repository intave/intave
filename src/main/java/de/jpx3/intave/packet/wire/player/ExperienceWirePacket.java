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
import de.jpx3.intave.packet.contract.mutable.MutableExperiencePacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

public final class ExperienceWirePacket {
	private ExperienceWirePacket() {}

	public static java.util.List<Class<?>> registeredClasses() {
		return java.util.Arrays.asList(Protocol5.class, Protocol47.class);
	}

	static abstract class Base extends AbstractMutable implements MutableExperiencePacket {
		protected float progress = 0;

		protected int level = 0;

		protected int totalExperience = 0;

		Base() {
			this(0, 0, 0);
		}

		Base(float progress, int level, int totalExperience) {
			this.progress = progress;
			this.level = level;
			this.totalExperience = totalExperience;
		}

		@Override
		public float progress() {
			return this.progress;
		}

		@Override
		public void setProgress(float value) {
			markMutated();
			this.progress = value;
		}

		@Override
		public int level() {
			return this.level;
		}

		@Override
		public void setLevel(int value) {
			markMutated();
			this.level = value;
		}

		@Override
		public int totalExperience() {
			return this.totalExperience;
		}

		@Override
		public void setTotalExperience(int value) {
			markMutated();
			this.totalExperience = value;
		}
	}

	static final class Protocol5 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.FLOAT, Protocol5::progress,
				ByteBufStreamCodecs.SIGNED_SHORT, Protocol5::level,
				ByteBufStreamCodecs.SIGNED_SHORT, Protocol5::totalExperience,
				Protocol5::new
			);

		Protocol5() {}

		Protocol5(float progress, int level, int totalExperience) {
			super(progress, level, totalExperience);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion == 5;
		}
	}

	static final class Protocol47 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.FLOAT, Protocol47::progress,
				ByteBufStreamCodecs.VARINT, Protocol47::level,
				ByteBufStreamCodecs.VARINT, Protocol47::totalExperience,
				Protocol47::new
			);

		Protocol47() {}

		Protocol47(float progress, int level, int totalExperience) {
			super(progress, level, totalExperience);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 47;
		}
	}
}

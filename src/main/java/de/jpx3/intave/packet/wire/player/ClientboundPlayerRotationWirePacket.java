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

import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.immutable.ClientboundPlayerRotationPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.Rotation;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.BOOLEAN;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.FLOAT;

public final class ClientboundPlayerRotationWirePacket {
	private ClientboundPlayerRotationWirePacket() {}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.asList(Protocol768.class, Protocol773.class));
	}

	static abstract class Base extends AbstractMutable implements ClientboundPlayerRotationPacket {
		final float yaw;
		final float pitch;

		Base(float yaw, float pitch) {
			this.yaw = yaw;
			this.pitch = pitch;
		}

		float clampPitch(float value) {
			return Math.max(-90.0F, Math.min(90.0F, value));
		}
	}

	static final class Protocol768 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol768> STREAM_CODEC = StreamCodec.compound(
			FLOAT, p -> p.yaw, FLOAT, p -> p.pitch, Protocol768::new
		);

		Protocol768() {
			this(0, 0);
		}

		Protocol768(float yaw, float pitch) {
			super(yaw, pitch);
		}

		@Override
		public boolean matchesReply(Rotation rotation) {
			return rotation.yaw() == yaw && rotation.pitch() == clampPitch(pitch % 360.0F);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 768 && protocolVersion < 773;
		}
	}

	static final class Protocol773 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol773> STREAM_CODEC = StreamCodec.compound(
			FLOAT, p -> p.yaw, BOOLEAN, p -> p.relativeYaw, FLOAT, p -> p.pitch, BOOLEAN, p -> p.relativePitch,
			Protocol773::new
		);

		private final boolean relativeYaw;
		private final boolean relativePitch;

		Protocol773() {
			this(0, false, 0, false);
		}

		Protocol773(float yaw, boolean relativeYaw, float pitch, boolean relativePitch) {
			super(yaw, pitch);
			this.relativeYaw = relativeYaw;
			this.relativePitch = relativePitch;
		}

		@Override
		public boolean matchesReply(Rotation rotation) {
			// Relative axes start from the client's view, which may have changed since its last movement.
			return (relativeYaw || rotation.yaw() == yaw) && (relativePitch || rotation.pitch() == clampPitch(pitch));
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 773;
		}
	}
}

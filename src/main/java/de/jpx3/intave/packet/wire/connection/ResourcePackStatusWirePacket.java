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

package de.jpx3.intave.packet.wire.connection;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.immutable.ResourcePackStatusPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

public final class ResourcePackStatusWirePacket {
	private ResourcePackStatusWirePacket() {
	}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.<Class<?>>asList(Protocol47.class, Protocol765.class));
	}

	public static ResourcePackStatusPacket of(UUID id, int action) {
		return new Protocol765(id, action);
	}

	static abstract class Base extends AbstractMutable implements ResourcePackStatusPacket {
		private final @Nullable UUID id;
		private final @Nullable String hash;
		private final int action;

		Base(@Nullable UUID id, @Nullable String hash, int action) {
			this.id = id;
			this.hash = hash;
			this.action = action;
		}

		@Override
		public @Nullable UUID id() {
			return id;
		}

		@Override
		public @Nullable String hash() {
			return hash;
		}

		@Override
		public int action() {
			return action;
		}
	}

	static final class Protocol47 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.stringCodec(40), Base::hash,
				ByteBufStreamCodecs.VARINT, Base::action,
				Protocol47::new
			);

		public Protocol47() {
			this("", ACCEPTED);
		}

		Protocol47(String hash, int action) {
			super(null, hash, action);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion == 47;
		}
	}

	static final class Protocol765 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol765> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.UUID, Base::id,
				ByteBufStreamCodecs.VARINT, Base::action,
				Protocol765::new
			);

		public Protocol765() {
			this(new UUID(0L, 0L), INVALID_URL);
		}

		Protocol765(UUID id, int action) {
			super(id, null, action);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 765;
		}
	}
}

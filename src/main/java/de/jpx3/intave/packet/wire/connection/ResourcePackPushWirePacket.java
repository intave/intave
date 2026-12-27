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
import de.jpx3.intave.packet.contract.immutable.ResourcePackPushPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.ChatComponent;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

public final class ResourcePackPushWirePacket {
	private ResourcePackPushWirePacket() {
	}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.<Class<?>>asList(Protocol47.class, Protocol765.class));
	}

	public static ResourcePackPushPacket of(UUID id, String url, String hash, boolean required, @Nullable ChatComponent prompt) {
		return new Protocol765(id, url, hash, required, prompt);
	}

	static abstract class Base extends AbstractMutable implements ResourcePackPushPacket {
		private final @Nullable UUID id;
		private final String url;
		private final String hash;
		private final boolean required;
		private final @Nullable ChatComponent prompt;

		Base(@Nullable UUID id, String url, String hash, boolean required, @Nullable ChatComponent prompt) {
			this.id = id;
			this.url = url;
			this.hash = hash;
			this.required = required;
			this.prompt = prompt;
		}

		@Override
		public @Nullable UUID id() {
			return id;
		}

		@Override
		public String url() {
			return url;
		}

		@Override
		public String hash() {
			return hash;
		}

		@Override
		public boolean required() {
			return required;
		}

		@Override
		public @Nullable ChatComponent prompt() {
			return prompt;
		}
	}

	static final class Protocol47 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.VARINT_STRING, Base::url,
				ByteBufStreamCodecs.stringCodec(40), Base::hash,
				Protocol47::new
			);

		public Protocol47() {
			this("", "");
		}

		Protocol47(String url, String hash) {
			super(null, url, hash, false, null);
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
				ByteBufStreamCodecs.VARINT_STRING, Base::url,
				ByteBufStreamCodecs.stringCodec(40), Base::hash,
				ByteBufStreamCodecs.BOOLEAN, Base::required,
				ByteBufStreamCodecs.optionalCodecOf(ChatComponent.NBT_CODEC), Base::prompt,
				Protocol765::new
			);

		public Protocol765() {
			this(new UUID(0L, 0L), "", "", false, null);
		}

		Protocol765(UUID id, String url, String hash, boolean required, @Nullable ChatComponent prompt) {
			super(id, url, hash, required, prompt);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 765;
		}
	}
}

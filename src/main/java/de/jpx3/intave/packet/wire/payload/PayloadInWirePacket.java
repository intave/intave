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

package de.jpx3.intave.packet.wire.payload;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.mutable.MutablePayloadInPacket;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

public final class PayloadInWirePacket {
	private PayloadInWirePacket() {}

	public static MutablePayloadInPacket of(String tag, byte[] payload) {
		return new Protocol47(tag, payload);
	}

	public static List<Class<?>> registeredClasses() {
		return Arrays.asList(Protocol5.class, Protocol47.class);
	}

	static abstract class Base extends AbstractPayloadWirePacket implements MutablePayloadInPacket {
		Base(String tag, byte[] payload) { super(tag, payload); }
		Base(ByteBuf input, boolean legacy) { super(input, legacy); }

		@Override
		public byte[] payload() {
			markMutated();
			return this.payload;
		}

		@Override
		public Optional<String> clientBrand() {
			if (!"MC|Brand".equalsIgnoreCase(tag) && !"minecraft:brand".equalsIgnoreCase(tag)) {
				return Optional.empty();
			}
			ByteBuf input = Unpooled.wrappedBuffer(payload);
			try {
				return Optional.of(ByteBufStreamCodecs.VARINT_STRING.decode(input));
			} catch (RuntimeException malformedPayload) {
				return Optional.empty();
			} finally {
				input.release();
			}
		}

		/** REGISTER and UNREGISTER use the same NUL-delimited UTF-8 body across protocol versions. */
		@Override
		public Optional<ChannelRegistration> channelRegistration() {
			boolean register = "REGISTER".equals(tag) || "minecraft:register".equals(tag);
			if (!register && !"UNREGISTER".equals(tag) && !"minecraft:unregister".equals(tag)) {
				return Optional.empty();
			}
			try {
				String body = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(payload)).toString();
				List<String> names = Arrays.asList(body.split("\0"));
				if (names.isEmpty() || names.contains("")) return Optional.empty();
				return Optional.of(new ChannelRegistration(register, names));
			} catch (CharacterCodingException malformed) {
				return Optional.empty();
			}
		}
	}

	static final class Protocol5 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC =
			StreamCodec.of((out, packet) -> packet.encode(out, true), Protocol5::new);

		Protocol5() { super("", new byte[0]); }
		private Protocol5(ByteBuf input) { super(input, true); }

		@Override public boolean appliesTo(int protocol) { return protocol == 5; }

		@Override
		public Optional<String> clientBrand() {
			if (!"MC|Brand".equalsIgnoreCase(tag)) return Optional.empty();
			return Optional.of(new String(payload, StandardCharsets.UTF_8));
		}
	}

	static final class Protocol47 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC =
			StreamCodec.of((out, packet) -> packet.encode(out, false), Protocol47::new);

		Protocol47() { super("", new byte[0]); }
		private Protocol47(String tag, byte[] payload) { super(tag, payload); }
		private Protocol47(ByteBuf input) { super(input, false); }

		@Override public boolean appliesTo(int protocol) { return protocol >= 47; }
	}
}

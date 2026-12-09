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
import java.util.Collections;
import java.util.List;
import java.util.Optional;

public class PayloadInWirePacket extends AbstractPayloadWirePacket implements MutablePayloadInPacket {
	public static final StreamCodec<ByteBuf, ByteBuf, PayloadInWirePacket> STREAM_CODEC =
		StreamCodec.ofMember(PayloadInWirePacket::encode, PayloadInWirePacket::new);

	public PayloadInWirePacket() {
		this("", new byte[0]);
	}

	public PayloadInWirePacket(String tag, byte[] payload) {
		super(tag, payload);
	}

	private PayloadInWirePacket(ByteBuf input) {
		super(input);
	}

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

	@Override
	public boolean appliesTo(int protocolVersion) {
		return protocolVersion >= 47;
	}

	/** REGISTER and UNREGISTER use the same NUL-delimited UTF-8 body across protocol versions. */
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

	public static final class ChannelRegistration {
		private final boolean register;
		private final List<String> names;

		private ChannelRegistration(boolean register, List<String> names) {
			this.register = register;
			this.names = Collections.unmodifiableList(names);
		}

		public boolean register() { return register; }
		public List<String> names() { return names; }
	}
}

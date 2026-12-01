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

package de.jpx3.intave.packet.wire.chat;

import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.mutable.MutableChatCommandPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.*;
import static de.jpx3.intave.packet.contract.PacketType.Client.CHAT_COMMAND;
import static de.jpx3.intave.packet.contract.PacketType.Client.CHAT_COMMAND_SIGNED;

public final class SignedChatCommandWirePacket {
	private SignedChatCommandWirePacket() {}

	public static List<Class<?>> registeredClasses() {
		return Arrays.asList(Protocol759.class, Protocol760.class, Protocol761.class, Protocol766.class, Protocol770.class);
	}

	abstract static class Base extends AbstractMutable implements MutableChatCommandPacket {
		private final PacketType.Client type;
		String command = "";
		private long timestamp, salt;
		private int signatureCount;
		private byte[] signaturesAndAcknowledgement;

		Base(PacketType.Client type, int emptyUpdateBytes) {
			this.type = type;
			signaturesAndAcknowledgement = new byte[emptyUpdateBytes];
		}

		@Override public boolean appliesTo(ConnectionState state, PacketType type) {
			return state == ConnectionState.PLAY && this.type == type;
		}
		@Override public String text() { return command; }
		@Override public boolean hasSignedArguments() { return signatureCount > 0; }
		@Override public void setText(String text) { command = text; markMutated(); }

		static <P extends Base> StreamCodec<ByteBuf, ByteBuf, P> codec(Supplier<P> factory, int maxLength) {
			StreamCodec<ByteBuf, ByteBuf, String> textCodec = stringCodec(maxLength);
			return StreamCodec.of((out, packet) -> {
				textCodec.encode(out, packet.command);
				packet.writeSigningData(out);
			}, in -> {
				P packet = factory.get();
				packet.command = textCodec.decode(in);
				packet.readSigningData(in);
				return packet;
			});
		}

		final void readSigningData(ByteBuf in) {
			timestamp = in.readLong();
			salt = in.readLong();
			signatureCount = count(in, in.readableBytes());
			signaturesAndAcknowledgement = bytes(in, in.readableBytes());
		}

		final void writeSigningData(ByteBuf out) {
			out.writeLong(timestamp);
			out.writeLong(salt);
			VARINT.encode(out, signatureCount);
			out.writeBytes(signaturesAndAcknowledgement);
		}
	}

	static final class Protocol759 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol759> STREAM_CODEC = codec(Protocol759::new, 256);
		Protocol759() { super(CHAT_COMMAND, 1); } // signed preview
		@Override public boolean appliesTo(int protocol) { return protocol == 759; }
	}

	static final class Protocol760 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol760> STREAM_CODEC = codec(Protocol760::new, 256);
		Protocol760() { super(CHAT_COMMAND, 3); } // preview, previous messages, optional last received
		@Override public boolean appliesTo(int protocol) { return protocol == 760; }
	}

	static final class Protocol761 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol761> STREAM_CODEC = codec(Protocol761::new, 256);
		Protocol761() { super(CHAT_COMMAND, 4); } // offset and 20 acknowledgement bits
		@Override public boolean appliesTo(int protocol) { return protocol >= 761 && protocol < 766; }
	}

	static final class Protocol766 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol766> STREAM_CODEC = codec(Protocol766::new, 32767);
		Protocol766() { super(CHAT_COMMAND_SIGNED, 4); }
		@Override public boolean appliesTo(int protocol) { return protocol >= 766 && protocol < 770; }
	}

	static final class Protocol770 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol770> STREAM_CODEC = codec(Protocol770::new, 32767);
		Protocol770() { super(CHAT_COMMAND_SIGNED, 5); } // acknowledgement checksum
		@Override public boolean appliesTo(int protocol) { return protocol >= 770; }
	}
}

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
import de.jpx3.intave.packet.contract.mutable.MutableChatCommand;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

import java.util.function.Supplier;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.*;

abstract class AbstractSignedChatCommand extends AbstractMutable implements MutableChatCommand {
	String command = "";
	private long timestamp;
	private long salt;
	private int signatureCount;
	private byte[] signaturesAndAcknowledgement;

	AbstractSignedChatCommand(int emptyUpdateBytes) {
		signaturesAndAcknowledgement = new byte[emptyUpdateBytes];
	}

	@Override public String text() { return command; }
	@Override public boolean hasSignedArguments() { return signatureCount > 0; }
	@Override public void setText(String text) { command = text; markMutated(); }

	static <P extends AbstractSignedChatCommand> StreamCodec<ByteBuf, ByteBuf, P> codec(Supplier<P> factory, int maxLength) {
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

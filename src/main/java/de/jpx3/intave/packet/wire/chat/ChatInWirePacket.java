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

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.mutable.MutableChatInPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

import java.time.Instant;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;

public final class ChatInWirePacket {
	private ChatInWirePacket() {
	}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.<Class<?>>asList(
			Protocol5.class,
			Protocol315.class,
			Protocol759.class,
			Protocol760.class,
			Protocol761.class,
			Protocol770.class
		));
	}

	abstract static class Base extends AbstractMutable implements MutableChatInPacket {
		private String text;

		protected Base() {
			this("");
		}

		protected Base(String text) {
			this.text = text;
		}

		@Override
		public String text() {
			return text;
		}

		@Override
		public void setText(String value) {
			markMutated();
			text = value;
		}
	}

	static final class Protocol5 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.stringCodec(100), Base::text,
				Protocol5::new
			);

		public Protocol5() {
			super();
		}

		public Protocol5(String text) {
			super(text);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return (protocolVersion == 5 || protocolVersion >= 47) && protocolVersion < 315;
		}
	}

	static final class Protocol315 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol315> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.stringCodec(256), Protocol315::text,
				Protocol315::new
			);

		public Protocol315() {
			super();
		}

		public Protocol315(String text) {
			super(text);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 315 && protocolVersion < 759;
		}
	}

	abstract static class Signed extends Base {
		private Instant timestamp;
		private long salt;
		byte[] signature;

		Signed(String text, Instant timestamp, long salt, byte[] signature) {
			super(text);
			this.timestamp = timestamp;
			this.salt = salt;
			this.signature = signature;
		}

		public Instant timestamp() {
			return timestamp;
		}

		public void setTimestamp(Instant value) {
			markMutated();
			timestamp = value;
		}

		public long salt() {
			return salt;
		}

		public void setSalt(long value) {
			markMutated();
			salt = value;
		}

		public byte[] signature() {
			markMutated();
			return signature;
		}

		public void setSignature(byte[] value) {
			markMutated();
			signature = value;
		}
	}

	abstract static class Preview extends Signed {
		private boolean signedPreview;

		Preview(String text, Instant timestamp, long salt, byte[] signature, boolean signedPreview) {
			super(text, timestamp, salt, signature);
			this.signedPreview = signedPreview;
		}

		public boolean signedPreview() {
			return signedPreview;
		}

		public void setSignedPreview(boolean value) {
			markMutated();
			signedPreview = value;
		}
	}

	static final class Protocol759 extends Preview {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol759> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.stringCodec(256), Base::text,
				ByteBufStreamCodecs.INSTANT, Signed::timestamp,
				ByteBufStreamCodecs.LONG, Signed::salt,
				ByteBufStreamCodecs.VARINT_BYTES, packet -> packet.signature,
				ByteBufStreamCodecs.BOOLEAN, Preview::signedPreview,
				Protocol759::new
			);

		public Protocol759() {
			this("", Instant.EPOCH, 0, new byte[0], false);
		}

		Protocol759(String text, Instant timestamp, long salt, byte[] signature, boolean signedPreview) {
			super(text, timestamp, salt, signature, signedPreview);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion == 759;
		}
	}

	static final class Protocol760 extends Preview {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol760> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.stringCodec(256), Base::text,
				ByteBufStreamCodecs.INSTANT, Signed::timestamp,
				ByteBufStreamCodecs.LONG, Signed::salt,
				ByteBufStreamCodecs.VARINT_BYTES, packet -> packet.signature,
				ByteBufStreamCodecs.BOOLEAN, Preview::signedPreview,
				ChatLastSeenMessage.STREAM_CODEC.toListCodec(ByteBufStreamCodecs.VARINT), packet -> packet.lastSeen,
				ByteBufStreamCodecs.optionalCodecOf(ChatLastSeenMessage.STREAM_CODEC), packet -> packet.lastReceived,
				Protocol760::new
			);

		private List<ChatLastSeenMessage> lastSeen;
		private ChatLastSeenMessage lastReceived;

		public Protocol760() {
			this("", Instant.EPOCH, 0, new byte[0], false, Collections.emptyList(), null);
		}

		public Protocol760(
			String text, Instant timestamp, long salt, byte[] signature, boolean signedPreview,
			List<ChatLastSeenMessage> lastSeen, ChatLastSeenMessage lastReceived
		) {
			super(text, timestamp, salt, signature, signedPreview);
			this.lastSeen = lastSeen;
			this.lastReceived = lastReceived;
		}

		public List<ChatLastSeenMessage> lastSeen() {
			markMutated();
			return lastSeen;
		}

		public void setLastSeen(List<ChatLastSeenMessage> value) {
			markMutated();
			lastSeen = value;
		}

		public ChatLastSeenMessage lastReceived() {
			markMutated();
			return lastReceived;
		}

		public void setLastReceived(ChatLastSeenMessage value) {
			markMutated();
			lastReceived = value;
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion == 760;
		}
	}

	abstract static class Acknowledged extends Signed {
		private int offset;
		BitSet acknowledged;

		Acknowledged(
			String text, Instant timestamp, long salt, byte[] signature, int offset, BitSet acknowledged
		) {
			super(text, timestamp, salt, signature);
			this.offset = offset;
			this.acknowledged = acknowledged;
		}

		public int offset() {
			return offset;
		}

		public void setOffset(int value) {
			markMutated();
			offset = value;
		}

		public BitSet acknowledged() {
			markMutated();
			return acknowledged;
		}

		public void setAcknowledged(BitSet value) {
			markMutated();
			acknowledged = value;
		}
	}

	static final class Protocol761 extends Acknowledged {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol761> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.stringCodec(256), Base::text,
				ByteBufStreamCodecs.INSTANT, Signed::timestamp,
				ByteBufStreamCodecs.LONG, Signed::salt,
				ByteBufStreamCodecs.optionalCodecOf(ByteBufStreamCodecs.fixedByteArray(256)), packet -> packet.signature,
				ByteBufStreamCodecs.VARINT, Acknowledged::offset,
				ByteBufStreamCodecs.fixedBitSet(20), packet -> packet.acknowledged,
				Protocol761::new
			);

		public Protocol761() {
			this("", Instant.EPOCH, 0, null, 0, new BitSet());
		}

		Protocol761(String text, Instant timestamp, long salt, byte[] signature, int offset, BitSet acknowledged) {
			super(text, timestamp, salt, signature, offset, acknowledged);
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 761 && protocolVersion < 770;
		}
	}

	static final class Protocol770 extends Acknowledged {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol770> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.stringCodec(256), Base::text,
				ByteBufStreamCodecs.INSTANT, Signed::timestamp,
				ByteBufStreamCodecs.LONG, Signed::salt,
				ByteBufStreamCodecs.optionalCodecOf(ByteBufStreamCodecs.fixedByteArray(256)), packet -> packet.signature,
				ByteBufStreamCodecs.VARINT, Acknowledged::offset,
				ByteBufStreamCodecs.fixedBitSet(20), packet -> packet.acknowledged,
				ByteBufStreamCodecs.BYTE, Protocol770::checksum,
				Protocol770::new
			);

		private byte checksum;

		public Protocol770() {
			this("", Instant.EPOCH, 0, null, 0, new BitSet(), (byte) 0);
		}

		public Protocol770(
			String text, Instant timestamp, long salt, byte[] signature, int offset, BitSet acknowledged, byte checksum
		) {
			super(text, timestamp, salt, signature, offset, acknowledged);
			this.checksum = checksum;
		}

		public byte checksum() {
			return checksum;
		}

		public void setChecksum(byte value) {
			markMutated();
			checksum = value;
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 770;
		}
	}
}

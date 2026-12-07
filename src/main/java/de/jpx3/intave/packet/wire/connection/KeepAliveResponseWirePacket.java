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

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.PacketType;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class KeepAliveResponseWirePacket {
	private KeepAliveResponseWirePacket() {
	}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.<Class<?>>asList(
			Protocol47.class,
			Protocol340.class
		));
	}

	static final class Protocol47 extends KeepAliveWirePacket.Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.VARINT.beforeAndAfter(Integer::longValue, Math::toIntExact), KeepAliveWirePacket.Base::id,
				Protocol47::new
			);

		public Protocol47() {
			this(0);
		}

		public Protocol47(long id) {
			super(id);
		}

		@Override
		public PacketType type() {
			return PacketType.Client.KEEP_ALIVE_IN;
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 47 && protocolVersion < 340;
		}
	}

	static final class Protocol340 extends KeepAliveWirePacket.Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol340> STREAM_CODEC =
			StreamCodec.compound(
				ByteBufStreamCodecs.LONG, Protocol340::id,
				Protocol340::new
			);

		public Protocol340() {
			this(0);
		}

		public Protocol340(long id) {
			super(id);
		}

		@Override
		public PacketType type() {
			return PacketType.Client.KEEP_ALIVE_IN;
		}

		@Override
		public boolean appliesTo(int protocolVersion) {
			return protocolVersion >= 340;
		}
	}
}

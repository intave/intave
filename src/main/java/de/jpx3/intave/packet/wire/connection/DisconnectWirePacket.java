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

import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.mutable.MutableDisconnectPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.ChatComponent;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.List;

public final class DisconnectWirePacket {
	private DisconnectWirePacket() {}

	public static List<Class<?>> registeredClasses() {
		return Arrays.asList(Protocol5.class, Protocol765.class);
	}

	static abstract class Base extends AbstractMutable implements MutableDisconnectPacket {
		private ChatComponent reason;

		Base() {
			this(ChatComponent.legacy(""));
		}

		Base(ChatComponent reason) {
			this.reason = reason;
		}

		@Override
		public ChatComponent reason() {
			return reason;
		}

		@Override
		public void setReasonText(String reason) {
			this.reason = ChatComponent.legacy(reason);
			markMutated();
		}

		@Override
		public PacketType type() {
			return PacketType.Server.DISCONNECT;
		}

		@Override
		public boolean appliesTo(ConnectionState state) {
			return state == ConnectionState.PLAY || state == ConnectionState.CONFIGURATION;
		}
	}

	static final class Protocol5 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC =
			ChatComponent.JSON_CODEC.beforeAndAfter(Protocol5::new, Base::reason);

		Protocol5() {}

		private Protocol5(ChatComponent reason) {
			super(reason);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return (protocol == 5 || protocol >= 47) && protocol < 765;
		}
	}

	static final class Protocol765 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol765> STREAM_CODEC =
			ChatComponent.NBT_CODEC.beforeAndAfter(Protocol765::new, Base::reason);

		Protocol765() {}

		private Protocol765(ChatComponent reason) {
			super(reason);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 765;
		}
	}
}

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
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.mutable.MutableHandshakePacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

import java.nio.charset.StandardCharsets;

public final class HandshakeWirePacket extends AbstractMutable implements MutableHandshakePacket {
	private static final StreamCodec<ByteBuf, ByteBuf, String> SERVER_ADDRESS =
		StreamCodec.of(
			(output, address) -> {
				byte[] bytes = address.getBytes(StandardCharsets.UTF_8);
				ByteBufStreamCodecs.VARINT.encode(output, bytes.length);
				output.writeBytes(bytes);
			},
			input -> {
				int length = ByteBufStreamCodecs.VARINT.decode(input);
				if (length < 0 || length > input.readableBytes() - 3) {
					throw new IllegalArgumentException(
						"Invalid handshake server address length: " + length);
				}
				byte[] bytes = new byte[length];
				input.readBytes(bytes);
				return new String(bytes, StandardCharsets.UTF_8);
			});
	private static final StreamCodec<ByteBuf, ByteBuf, Intent> INTENT = ByteBufStreamCodecs.enumCodec(
		Intent.values(), ByteBufStreamCodecs.VARINT.beforeAndAfter(id -> id - 1, index -> index + 1));
	public static final StreamCodec<ByteBuf, ByteBuf, HandshakeWirePacket> STREAM_CODEC =
		StreamCodec.compound(
			ByteBufStreamCodecs.VARINT,
			HandshakeWirePacket::protocolVersion,
			SERVER_ADDRESS,
			HandshakeWirePacket::serverAddress,
			ByteBufStreamCodecs.UNSIGNED_SHORT,
			HandshakeWirePacket::serverPort,
			INTENT,
			packet -> packet.intent,
			HandshakeWirePacket::new);

	private int protocolVersion;
	private String serverAddress;
	private int serverPort;
	private Intent intent;

	public HandshakeWirePacket() {
		this(0, "", 0, Intent.STATUS);
	}

	public HandshakeWirePacket(
		int protocolVersion,
		String serverAddress,
		int serverPort,
		ConnectionState nextConnectionState) {
		this(protocolVersion, serverAddress, serverPort, Intent.forState(nextConnectionState));
	}

	private HandshakeWirePacket(int protocolVersion, String serverAddress, int serverPort, Intent intent) {
		this.protocolVersion = protocolVersion;
		this.serverAddress = serverAddress;
		this.serverPort = serverPort;
		this.intent = intent;
	}

	@Override
	public int protocolVersion() {
		return this.protocolVersion;
	}

	@Override
	public String serverAddress() {
		return this.serverAddress;
	}

	@Override
	public int serverPort() {
		return this.serverPort;
	}

	@Override
	public ConnectionState nextConnectionState() {
		return intent.nextState;
	}

	@Override
	public void setProtocolVersion(int protocolVersion) {
		markMutated();
		this.protocolVersion = protocolVersion;
	}

	@Override
	public void setServerAddress(String serverAddress) {
		markMutated();
		this.serverAddress = serverAddress;
	}

	@Override
	public void setServerPort(int serverPort) {
		markMutated();
		this.serverPort = serverPort;
	}

	@Override
	public void setNextConnectionState(ConnectionState nextConnectionState) {
		markMutated();
		if (intent.nextState != nextConnectionState) {
			intent = Intent.forState(nextConnectionState);
		}
	}

	@Override
	public String toString() {
		return "HandshakeWirePacket{"
			+ "protocolVersion="
			+ protocolVersion
			+ ", serverAddress='"
			+ serverAddress
			+ '\''
			+ ", serverPort="
			+ serverPort
			+ ", intent="
			+ intent
			+ '}';
	}

	@Override
	public int hashCode() {
		int result = Integer.hashCode(this.protocolVersion);
		result = 31 * result + this.serverAddress.hashCode();
		result = 31 * result + Integer.hashCode(this.serverPort);
		result = 31 * result + this.intent.hashCode();
		return result;
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj) {
			return true;
		}
		if (!(obj instanceof HandshakeWirePacket)) {
			return false;
		}
		HandshakeWirePacket other = (HandshakeWirePacket) obj;
		return this.protocolVersion == other.protocolVersion
			&& this.serverAddress.equals(other.serverAddress)
			&& this.serverPort == other.serverPort
			&& this.intent == other.intent;
	}

	// Both LOGIN and TRANSFER enter the login state, but the server distinguishes their wire IDs.
	private enum Intent {
		STATUS(ConnectionState.STATUS),
		LOGIN(ConnectionState.LOGIN),
		TRANSFER(ConnectionState.LOGIN);

		private final ConnectionState nextState;

		Intent(ConnectionState nextState) {
			this.nextState = nextState;
		}

		private static Intent forState(ConnectionState state) {
			if (state == ConnectionState.STATUS) return STATUS;
			if (state == ConnectionState.LOGIN) return LOGIN;
			throw new IllegalArgumentException("Invalid handshake connection state: " + state);
		}
	}
}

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
import de.jpx3.intave.packet.contract.immutable.JoinGamePacket;
import io.netty.buffer.ByteBuf;

public final class JoinGameWirePacket implements JoinGamePacket {
	public static final StreamCodec<ByteBuf, ByteBuf, JoinGameWirePacket> STREAM_CODEC = StreamCodec.of(
		(output, packet) -> {
			if (packet.worldData == null) {
				throw new IllegalStateException("Join Game requires the world's login data");
			}
			output.writeInt(packet.entityId);
			output.writeBytes(packet.worldData);
		},
		input -> new JoinGameWirePacket(input.readInt(), ByteBufStreamCodecs.bytes(input, input.readableBytes()))
	);

	private final int entityId;
	// The fields after the entity ID vary by client version. Forward them verbatim.
	private final byte[] worldData;

	public JoinGameWirePacket() {
		this(0, null);
	}

	private JoinGameWirePacket(int entityId, byte[] worldData) {
		this.entityId = entityId;
		this.worldData = worldData;
	}

	@Override
	public int entityId() {
		return entityId;
	}

	@Override
	public boolean appliesTo(int protocolVersion) {
		return (protocolVersion == 5 || protocolVersion >= 47);
	}
}

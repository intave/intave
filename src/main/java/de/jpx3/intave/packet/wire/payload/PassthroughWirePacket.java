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
import de.jpx3.intave.packet.ConnectionState;
import de.jpx3.intave.packet.contract.PacketContract;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

import java.util.EnumSet;

import static de.jpx3.intave.packet.contract.PacketType.Server.*;

/** Play packets whose payload is forwarded intact without interpreting version-specific fields. */
public final class PassthroughWirePacket extends AbstractMutable implements PacketContract {
	private static final EnumSet<PacketType.Server> TYPES = EnumSet.of(
		SPAWN_ENTITY_EXPERIENCE_ORB, SPAWN_ENTITY_PAINTING, SPAWN_ENTITY_WEATHER,
		ENTITY_EQUIPMENT, ENTITY_HEAD_ROTATION, ENTITY_SOUND, WORLD_PARTICLES, CUSTOM_SOUND_EFFECT, NAMED_SOUND_EFFECT
	);
	public static final StreamCodec<ByteBuf, ByteBuf, PassthroughWirePacket> STREAM_CODEC = StreamCodec.of(
		(output, packet) -> output.writeBytes(packet.payload),
		input -> new PassthroughWirePacket(ByteBufStreamCodecs.bytes(input, input.readableBytes()))
	);
	private final byte[] payload;

	public PassthroughWirePacket() {
		this(new byte[0]);
	}

	private PassthroughWirePacket(byte[] payload) {
		this.payload = payload;
	}

	@Override
	public boolean appliesTo(ConnectionState state, PacketType type) {
		return state == ConnectionState.PLAY && TYPES.contains(type);
	}

	@Override
	public boolean appliesTo(int protocol) {
		return protocol >= 47;
	}
}

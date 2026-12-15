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

import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.PacketType;
import io.netty.buffer.ByteBuf;

public final class SpawnEntityExperienceOrbWirePacket extends PassthroughWirePacket {
	public static final StreamCodec<ByteBuf, ByteBuf, SpawnEntityExperienceOrbWirePacket> STREAM_CODEC =
		PAYLOAD.beforeAndAfter(SpawnEntityExperienceOrbWirePacket::new, packet -> packet.payload);

	public SpawnEntityExperienceOrbWirePacket() {}

	private SpawnEntityExperienceOrbWirePacket(byte[] payload) {
		super(payload);
	}

	@Override
	public PacketType type() {
		return PacketType.Server.SPAWN_ENTITY_EXPERIENCE_ORB;
	}

	@Override
	public boolean appliesTo(int protocol) {
		return (protocol == 5 || protocol >= 47);
	}
}

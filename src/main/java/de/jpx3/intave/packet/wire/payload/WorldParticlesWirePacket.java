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
import de.jpx3.intave.share.Position;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT_STRING;
import static de.jpx3.intave.version.ProtocolVersions.*;

public final class WorldParticlesWirePacket extends PassthroughWirePacket {
	public static final StreamCodec<ByteBuf, ByteBuf, WorldParticlesWirePacket> STREAM_CODEC =
		PAYLOAD.beforeAndAfter(WorldParticlesWirePacket::new, packet -> packet.payload);

	public WorldParticlesWirePacket() {}

	private WorldParticlesWirePacket(byte[] payload) {
		super(payload);
	}

	public static WorldParticlesWirePacket stationaryMarker(int protocol, Position position) {
		if (protocol >= VER_1_19_4) {
			throw new IllegalArgumentException("Use display entities for protocol " + protocol);
		}
		ByteBuf output = Unpooled.buffer();
		try {
			if (protocol == VER_1_7_10) {
				VARINT_STRING.encode(output, "largeexplode");
			} else {
				int id = explosionParticleId(protocol);
				if (protocol >= VER_1_19) {
					VARINT.encode(output, id);
				} else {
					output.writeInt(id);
				}
				output.writeBoolean(false);
			}
			if (protocol >= VER_1_15) {
				Position.STREAM_CODEC.encode(output, position);
			} else {
				output.writeFloat((float) position.getX());
				output.writeFloat((float) position.getY());
				output.writeFloat((float) position.getZ());
			}

			// Count zero passes the offsets directly to a single sprite. The stationary
			// explosion particle uses 2 - xSpeed as its half-width, in blocks.
			output.writeFloat(2.0f - 1.0f / 32);
			output.writeFloat(0);
			output.writeFloat(0);
			output.writeFloat(1);
			output.writeInt(0);
			return new WorldParticlesWirePacket(PAYLOAD.decode(output));
		} finally {
			output.release();
		}
	}

	private static int explosionParticleId(int protocol) {
		if (protocol < VER_1_13) {
			return 1;
		}
		if (protocol < VER_1_14) {
			return 19;
		}
		if (protocol < VER_1_17) {
			return 22;
		}
		if (protocol < VER_1_18) {
			return 24;
		}
		return 23;
	}

	@Override
	public PacketType type() {
		return PacketType.Server.WORLD_PARTICLES;
	}

	@Override
	public boolean appliesTo(int protocol) {
		return (protocol == 5 || protocol >= 47);
	}
}

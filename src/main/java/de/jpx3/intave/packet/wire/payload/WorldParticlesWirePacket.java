/*
 * Copyright 2027 Intave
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

	public static WorldParticlesWirePacket happyVillager(int protocol, Position position) {
		return simpleParticle(protocol, position, "happyVillager", happyVillagerId(protocol), 0, 1);
	}

	public static WorldParticlesWirePacket stationaryMarker(int protocol, Position position) {
		if (protocol >= VER_1_19_4) {
			throw new IllegalArgumentException("Use display entities for protocol " + protocol);
		}
		// Count zero passes the offsets directly to a single sprite. The stationary
		// explosion particle uses 2 - xSpeed as its half-width, in blocks.
		return simpleParticle(protocol, position, "largeexplode", explosionParticleId(protocol), 2.0f - 1.0f / 32, 0);
	}

	private static WorldParticlesWirePacket simpleParticle(int protocol, Position position, String legacyName,
	                                                       int id, float offsetX, int count) {
		ByteBuf output = Unpooled.buffer(64);
		try {
			boolean trailingId = protocol >= VER_1_20_5 && protocol < VER_26_3;
			if (protocol == VER_1_7_10) {
				VARINT_STRING.encode(output, legacyName);
			} else {
				if (protocol < VER_1_19) {
					output.writeInt(id);
				} else if (!trailingId) {
					VARINT.encode(output, id);
				}
				output.writeBoolean(false); // Override particle limiter
				if (protocol >= VER_1_21_4) {
					output.writeBoolean(false); // Always show
				}
			}
			if (protocol >= VER_1_15) {
				Position.STREAM_CODEC.encode(output, position);
			} else {
				output.writeFloat((float) position.getX());
				output.writeFloat((float) position.getY());
				output.writeFloat((float) position.getZ());
			}

			output.writeFloat(offsetX);
			output.writeFloat(0);
			output.writeFloat(0);
			output.writeFloat(1);
			if (protocol >= VER_26_3) {
				// Speed is per axis starting in 26.3.
				output.writeFloat(1);
				output.writeFloat(1);
				VARINT.encode(output, count);
				VARINT.encode(output, 0); // Default randomization
			} else {
				output.writeInt(count);
			}
			if (trailingId) {
				VARINT.encode(output, id);
			}
			return STREAM_CODEC.decode(output);
		} finally {
			output.release();
		}
	}

	private static int happyVillagerId(int protocol) {
		if (protocol < VER_1_13) {
			return 21;
		}
		if (protocol < VER_1_14) {
			return 24;
		}
		if (protocol < VER_1_16) {
			return 28;
		}
		if (protocol < VER_1_17) {
			return 30;
		}
		if (protocol < VER_1_18) {
			return 32;
		}
		if (protocol < VER_1_19) {
			return 31;
		}
		if (protocol < VER_1_19_4) {
			return 35;
		}
		if (protocol == VER_1_19_4 || protocol == VER_1_20_3) {
			return 38;
		}
		if (protocol < VER_1_20_3) {
			return 36;
		}
		if (protocol < VER_1_21_4) {
			return 40;
		}
		if (protocol < VER_1_21_5) {
			return 41;
		}
		if (protocol < VER_1_21_9) {
			return 42;
		}
		if (protocol < VER_26_2) {
			return 43;
		}
		if (protocol < VER_26_3) {
			return 50;
		}
		if (protocol < VER_26_4) {
			return 53;
		}
		return 54;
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

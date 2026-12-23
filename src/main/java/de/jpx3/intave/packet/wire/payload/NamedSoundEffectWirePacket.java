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
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.Position;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;

public final class NamedSoundEffectWirePacket extends PassthroughWirePacket {
	public static final StreamCodec<ByteBuf, ByteBuf, NamedSoundEffectWirePacket> STREAM_CODEC =
		PAYLOAD.beforeAndAfter(NamedSoundEffectWirePacket::new, packet -> packet.payload);

	public NamedSoundEffectWirePacket() {}

	/** Inline sound events use a resource key instead of a version-specific registry ID. */
	public static NamedSoundEffectWirePacket master(int protocol, MinecraftKey sound, Position source,
	                                                float volume, float pitch, long seed) {
		if (protocol < 761) throw new IllegalArgumentException("Inline sounds require Minecraft 1.19.3 or later");
		ByteBuf buffer = Unpooled.buffer(64);
		try {
			VARINT.encode(buffer, 0); // Direct sound event
			MinecraftKey.STREAM_CODEC.encode(buffer, sound);
			buffer.writeBoolean(false); // Use the sound's normal attenuation range
			VARINT.encode(buffer, 0); // Master category
			buffer.writeInt((int) (source.getX() * 8));
			buffer.writeInt((int) (source.getY() * 8));
			buffer.writeInt((int) (source.getZ() * 8));
			buffer.writeFloat(volume).writeFloat(pitch).writeLong(seed);
			return STREAM_CODEC.decode(buffer);
		} finally {
			buffer.release();
		}
	}

	private NamedSoundEffectWirePacket(byte[] payload) {
		super(payload);
	}

	@Override
	public PacketType type() {
		return PacketType.Server.NAMED_SOUND_EFFECT;
	}

	@Override
	public boolean appliesTo(int protocol) {
		return (protocol == 5 || protocol >= 47);
	}
}

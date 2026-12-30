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

package de.jpx3.intave.packet.wire.chunk;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.immutable.ViewCenterPacket;
import io.netty.buffer.ByteBuf;

import static de.jpx3.intave.version.ProtocolVersions.VER_1_14;

public final class ViewCenterWirePacket implements ViewCenterPacket {
	public static final StreamCodec<ByteBuf, ByteBuf, ViewCenterWirePacket> STREAM_CODEC = StreamCodec.compound(
		ByteBufStreamCodecs.VARINT, ViewCenterWirePacket::chunkX,
		ByteBufStreamCodecs.VARINT, ViewCenterWirePacket::chunkZ,
		ViewCenterWirePacket::new
	);

	private final int chunkX;
	private final int chunkZ;

	public ViewCenterWirePacket() {
		this(0, 0);
	}

	public ViewCenterWirePacket(int chunkX, int chunkZ) {
		this.chunkX = chunkX;
		this.chunkZ = chunkZ;
	}

	@Override
	public boolean appliesTo(int protocolVersion) {
		return protocolVersion >= VER_1_14;
	}

	@Override
	public int chunkX() {
		return chunkX;
	}

	@Override
	public int chunkZ() {
		return chunkZ;
	}
}

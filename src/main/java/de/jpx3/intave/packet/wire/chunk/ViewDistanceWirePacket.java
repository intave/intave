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
import de.jpx3.intave.packet.contract.immutable.ViewDistancePacket;
import io.netty.buffer.ByteBuf;

import static de.jpx3.intave.version.ProtocolVersions.VER_1_14;

public final class ViewDistanceWirePacket implements ViewDistancePacket {
	public static final StreamCodec<ByteBuf, ByteBuf, ViewDistanceWirePacket> STREAM_CODEC = StreamCodec.compound(
		ByteBufStreamCodecs.VARINT, ViewDistanceWirePacket::viewDistance,
		ViewDistanceWirePacket::new
	);

	private final int viewDistance;

	public ViewDistanceWirePacket() {
		this(0);
	}

	public ViewDistanceWirePacket(int viewDistance) {
		this.viewDistance = viewDistance;
	}

	@Override
	public boolean appliesTo(int protocolVersion) {
		return protocolVersion >= VER_1_14;
	}

	@Override
	public int viewDistance() {
		return viewDistance;
	}
}

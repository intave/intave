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

package de.jpx3.intave.packet.wire.entity;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.immutable.AddEntityMotionPacket;
import de.jpx3.intave.share.Motion;
import io.netty.buffer.ByteBuf;

public final class AddEntityMotionWirePacket implements AddEntityMotionPacket {
	public static final StreamCodec<ByteBuf, ByteBuf, AddEntityMotionWirePacket> STREAM_CODEC = StreamCodec.compound(
		ByteBufStreamCodecs.VARINT, AddEntityMotionWirePacket::entityId,
		Motion.LOW_PRECISION_STREAM_CODEC, packet -> packet.motion,
		AddEntityMotionWirePacket::new
	);
	private final int id;
	private final Motion motion;

	public AddEntityMotionWirePacket() {
		this(0, Motion.newEmpty());
	}

	public AddEntityMotionWirePacket(int id, Motion motion) {
		this.id = id;
		this.motion = motion.copy();
	}

	@Override
	public int entityId() {
		return id;
	}

	@Override
	public Motion copyMotion() {
		return motion.copy();
	}

	@Override
	public boolean hasMotion() {
		return true;
	}

	@Override
	public boolean appliesTo(int protocol) {
		return protocol >= 778;
	}
}

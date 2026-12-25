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

package de.jpx3.intave.packet.wire.window;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.immutable.ContainerSlotStatePacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

public final class ContainerSlotStateWirePacket extends AbstractMutable implements ContainerSlotStatePacket {
	public static final StreamCodec<ByteBuf, ByteBuf, ContainerSlotStateWirePacket> STREAM_CODEC = StreamCodec.compound(
		ByteBufStreamCodecs.VARINT, ContainerSlotStateWirePacket::slot,
		ByteBufStreamCodecs.VARINT, ContainerSlotStateWirePacket::containerId,
		ByteBufStreamCodecs.BOOLEAN, ContainerSlotStateWirePacket::enabled,
		ContainerSlotStateWirePacket::new
	);

	private final int slot;
	private final int containerId;
	private final boolean enabled;

	public ContainerSlotStateWirePacket() {
		this(0, 0, false);
	}

	public ContainerSlotStateWirePacket(int slot, int containerId, boolean enabled) {
		this.slot = slot;
		this.containerId = containerId;
		this.enabled = enabled;
	}

	@Override
	public int slot() {
		return slot;
	}

	@Override
	public int containerId() {
		return containerId;
	}

	@Override
	public boolean enabled() {
		return enabled;
	}

	@Override
	public boolean appliesTo(int protocol) {
		return protocol >= 768;
	}
}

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

package de.jpx3.intave.packet.wire.vehicle;

import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.immutable.ClientboundVehicleMovePacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.PositionAndRotation;
import io.netty.buffer.ByteBuf;

public final class ClientboundVehicleMoveWirePacket extends AbstractMutable implements ClientboundVehicleMovePacket {
	public static final StreamCodec<ByteBuf, ByteBuf, ClientboundVehicleMoveWirePacket> STREAM_CODEC =
		PositionAndRotation.STREAM_CODEC.beforeAndAfter(ClientboundVehicleMoveWirePacket::new, ClientboundVehicleMoveWirePacket::positionAndRotation);

	private final PositionAndRotation target;

	public ClientboundVehicleMoveWirePacket() {
		this(new PositionAndRotation(0, 0, 0, 0, 0));
	}

	public ClientboundVehicleMoveWirePacket(PositionAndRotation target) {
		this.target = target;
	}

	@Override
	public PositionAndRotation positionAndRotation() {
		return target;
	}

	@Override
	public boolean appliesTo(int protocolVersion) {
		return protocolVersion >= 107;
	}
}

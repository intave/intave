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

package de.jpx3.intave.packet.wire.world;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.immutable.WorldBorderPacket;
import de.jpx3.intave.share.Position;
import io.netty.buffer.ByteBuf;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.enumValue;

public class WorldBorderWirePacket extends AbstractWorldBorderWirePacket implements WorldBorderPacket {
	public static final StreamCodec<ByteBuf, ByteBuf, WorldBorderWirePacket> STREAM_CODEC =
		StreamCodec.of(
			(output, packet) -> {
				ByteBufStreamCodecs.VARINT.encode(output, packet.action.ordinal());
				if (packet.center() != null) {
					output.writeDouble(packet.center.getX());
					output.writeDouble(packet.center.getZ());
				}
				if (packet.oldSize() != null) output.writeDouble(packet.oldSize);
				if (packet.size() != null || packet.newSize() != null)
					output.writeDouble(packet.newSize);
				if (packet.lerpTime() != null)
					ByteBufStreamCodecs.VARLONG.encode(output, packet.lerpTime);
				if (packet.absoluteMaxSize() != null)
					ByteBufStreamCodecs.VARINT.encode(output, packet.absoluteMaxSize);
				if (packet.action == Action.INITIALIZE
					|| packet.action == Action.WARNING_DISTANCE)
					ByteBufStreamCodecs.VARINT.encode(output, packet.warningDistance);
				if (packet.action == Action.INITIALIZE
					|| packet.action == Action.WARNING_DELAY)
					ByteBufStreamCodecs.VARINT.encode(output, packet.warningDelay);
			},
			input -> {
				Action action = enumValue(Action.values(), ByteBufStreamCodecs.VARINT.decode(input));
				boolean initialize = action == Action.INITIALIZE;
				Position center =
					initialize || action == Action.SET_CENTER
						? new Position(input.readDouble(), 0, input.readDouble())
						: new Position();
				double oldSize =
					initialize || action == Action.LERP_SIZE
						? input.readDouble()
						: 60000000;
				double newSize =
					initialize
						|| action == Action.LERP_SIZE
						|| action == Action.SET_SIZE
						? input.readDouble()
						: 60000000;
				long lerpTime =
					initialize || action == Action.LERP_SIZE
						? ByteBufStreamCodecs.VARLONG.decode(input)
						: 0;
				int absoluteMaxSize = initialize ? ByteBufStreamCodecs.VARINT.decode(input) : 29999984;
				int warningDistance =
					initialize || action == Action.WARNING_DISTANCE ? ByteBufStreamCodecs.VARINT.decode(input) : 5;
				int warningDelay =
					initialize || action == Action.WARNING_DELAY ? ByteBufStreamCodecs.VARINT.decode(input) : 15;
				return new WorldBorderWirePacket(
					action,
					center,
					oldSize,
					newSize,
					lerpTime,
					absoluteMaxSize,
					warningDistance,
					warningDelay);
			});

	public WorldBorderWirePacket() {
	}

	public WorldBorderWirePacket(
		Action action,
		Position center,
		double oldSize,
		double newSize,
		long lerpTime,
		int absoluteMaxSize,
		int warningDistance,
		int warningDelay) {
		super(action, center, oldSize, newSize, lerpTime, absoluteMaxSize, warningDistance, warningDelay);
	}

	@Override
	public boolean appliesTo(int protocolVersion) {
		return protocolVersion >= 47 && protocolVersion < 755;
	}

	public enum Action {
		SET_SIZE,
		LERP_SIZE,
		SET_CENTER,
		INITIALIZE,
		WARNING_DELAY,
		WARNING_DISTANCE
	}
}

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

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.immutable.SetBeaconPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import io.netty.buffer.ByteBuf;

public final class SetBeaconWirePacket extends AbstractMutable implements SetBeaconPacket {
	private static final StreamCodec<ByteBuf, ByteBuf, Integer> EFFECT = ByteBufStreamCodecs.optionalCodecOf(ByteBufStreamCodecs.VARINT);
	public static final StreamCodec<ByteBuf, ByteBuf, SetBeaconWirePacket> STREAM_CODEC = StreamCodec.compound(
		EFFECT, SetBeaconWirePacket::primaryEffect,
		EFFECT, SetBeaconWirePacket::secondaryEffect,
		SetBeaconWirePacket::new
	);

	private final Integer primary;
	private final Integer secondary;

	public SetBeaconWirePacket() {
		this(null, null);
	}

	public SetBeaconWirePacket(@Nullable Integer primary, @Nullable Integer secondary) {
		this.primary = primary;
		this.secondary = secondary;
	}

	@Override
	public @Nullable Integer primaryEffect() {
		return primary;
	}

	@Override
	public @Nullable Integer secondaryEffect() {
		return secondary;
	}

	@Override
	public boolean appliesTo(int protocol) {
		return protocol >= 768;
	}
}

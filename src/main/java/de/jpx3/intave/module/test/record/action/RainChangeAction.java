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

package de.jpx3.intave.module.test.record.action;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import io.netty.buffer.ByteBuf;

import java.util.Objects;

/** A rain threshold crossing in packet order relative to item use and release. */
public final class RainChangeAction extends Action {
	public static final StreamCodec<ByteBuf, ByteBuf, RainChangeAction> STREAM_CODEC = StreamCodec.compound(
		ByteBufStreamCodecs.BOOLEAN, action -> action.raining,
		ByteBufStreamCodecs.LONG, action -> action.frameIndex,
		RainChangeAction::new
	);
	public final boolean raining;
	public final long frameIndex;

	public RainChangeAction(boolean raining, long frameIndex) {
		this.raining = raining;
		this.frameIndex = frameIndex;
	}

	@Override public ActionType type() { return ActionType.RAIN_CHANGE; }

	@Override public boolean equals(Object other) {
		if (!(other instanceof RainChangeAction)) return false;
		RainChangeAction action = (RainChangeAction) other;
		return raining == action.raining && frameIndex == action.frameIndex;
	}

	@Override public int hashCode() { return Objects.hash(raining, frameIndex); }
}

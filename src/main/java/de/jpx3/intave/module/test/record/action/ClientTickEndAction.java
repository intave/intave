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
import org.jetbrains.annotations.NotNull;

/** The client closed a tick before the frame at this index. Idle ticks can share an index. */
public final class ClientTickEndAction extends Action {
	public static final StreamCodec<ByteBuf, ByteBuf, ClientTickEndAction> STREAM_CODEC =
		ByteBufStreamCodecs.LONG.beforeAndAfter(ClientTickEndAction::new, ClientTickEndAction::frameIndex);

	private final long frameIndex;

	public ClientTickEndAction(long frameIndex) {
		this.frameIndex = frameIndex;
	}

	public long frameIndex() {
		return frameIndex;
	}

	@Override
	public @NotNull ActionType type() {
		return ActionType.CLIENT_TICK_END;
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof ClientTickEndAction && ((ClientTickEndAction) other).frameIndex == frameIndex;
	}

	@Override
	public int hashCode() {
		return Long.hashCode(frameIndex);
	}
}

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
import de.jpx3.intave.share.PositionMoveRotation;
import io.netty.buffer.ByteBuf;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/** The state that a confirmed teleport left behind. Its reply is no movement, so no frame carries it. */
public final class TeleportAction extends Action {
	public static final StreamCodec<ByteBuf, ByteBuf, TeleportAction> STREAM_CODEC = StreamCodec.compound(
		PositionMoveRotation.STREAM_CODEC, TeleportAction::target,
		ByteBufStreamCodecs.BOOLEAN.nullable(ByteBufStreamCodecs.BOOLEAN), TeleportAction::onGround,
		ByteBufStreamCodecs.LONG, TeleportAction::frameIndex,
		TeleportAction::new
	);

	private final PositionMoveRotation target;
	private final @Nullable Boolean onGround;
	private final long frameIndex;

	public TeleportAction(PositionMoveRotation target, @Nullable Boolean onGround, long frameIndex) {
		this.target = target;
		this.onGround = onGround;
		this.frameIndex = frameIndex;
	}

	public PositionMoveRotation target() {
		return target;
	}

	public @Nullable Boolean onGround() {
		return onGround;
	}

	public long frameIndex() {
		return frameIndex;
	}

	@Override
	public @NotNull ActionType type() {
		return ActionType.TELEPORT;
	}

	@Override
	public boolean equals(Object obj) {
		if (!(obj instanceof TeleportAction)) {
			return false;
		}
		TeleportAction other = (TeleportAction) obj;
		return target.equals(other.target) && Objects.equals(onGround, other.onGround) && frameIndex == other.frameIndex;
	}

	@Override
	public int hashCode() {
		return Objects.hash(target, onGround, frameIndex);
	}

	@Override
	public String toString() {
		return "TeleportAction{target=" + target + ", onGround=" + onGround + ", frameIndex=" + frameIndex + "}";
	}
}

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
import de.jpx3.intave.share.MinecraftKey;
import io.netty.buffer.ByteBuf;

import java.util.Objects;

/** A delivered item cooldown update before the next recorded movement frame. */
public final class ItemCooldownAction extends Action {
	public static final StreamCodec<ByteBuf, ByteBuf, ItemCooldownAction> STREAM_CODEC = StreamCodec.compound(
		MinecraftKey.STREAM_CODEC, action -> action.group,
		ByteBufStreamCodecs.VARINT, action -> action.duration,
		ByteBufStreamCodecs.LONG, action -> action.frameIndex,
		ItemCooldownAction::new
	);
	public final MinecraftKey group;
	public final int duration;
	public final long frameIndex;

	public ItemCooldownAction(MinecraftKey group, int duration, long frameIndex) {
		this.group = Objects.requireNonNull(group);
		this.duration = duration;
		this.frameIndex = frameIndex;
	}

	@Override public ActionType type() { return ActionType.ITEM_COOLDOWN; }

	@Override public boolean equals(Object other) {
		if (!(other instanceof ItemCooldownAction)) return false;
		ItemCooldownAction action = (ItemCooldownAction) other;
		return group.equals(action.group) && duration == action.duration && frameIndex == action.frameIndex;
	}

	@Override public int hashCode() { return Objects.hash(group, duration, frameIndex); }
}

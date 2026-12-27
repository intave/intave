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

import de.jpx3.intave.check.movement.update.SetOrAddMotion;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.module.test.record.TickRange;
import de.jpx3.intave.share.Motion;
import io.netty.buffer.ByteBuf;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/** Every motion packet that {@link ReceiveVelocity} cannot describe: partial ones and those of the driven vehicle. */
public final class MotionChange extends Action {
	public static final StreamCodec<ByteBuf, ByteBuf, MotionChange> STREAM_CODEC = StreamCodec.compound(
		Motion.STREAM_CODEC, MotionChange::motion,
		ByteBufStreamCodecs.STRING.beforeAndAfter(SetOrAddMotion.Mode::valueOf, SetOrAddMotion.Mode::name), MotionChange::mode,
		ByteBufStreamCodecs.BOOLEAN, MotionChange::ofVehicle,
		TickRange.STREAM_CODEC, MotionChange::tickRange,
		MotionChange::new
	);

	private final Motion motion;
	private final SetOrAddMotion.Mode mode;
	private final boolean ofVehicle;
	private final TickRange tickRange;

	public MotionChange(Motion motion, SetOrAddMotion.Mode mode, boolean ofVehicle, TickRange tickRange) {
		this.motion = motion;
		this.mode = mode;
		this.ofVehicle = ofVehicle;
		this.tickRange = tickRange;
	}

	public Motion motion() {
		return motion;
	}

	public SetOrAddMotion.Mode mode() {
		return mode;
	}

	public boolean ofVehicle() {
		return ofVehicle;
	}

	public TickRange tickRange() {
		return tickRange;
	}

	@Override
	public @NotNull ActionType type() {
		return ActionType.MOTION_CHANGE;
	}

	@Override
	public boolean equals(Object obj) {
		if (!(obj instanceof MotionChange)) {
			return false;
		}
		MotionChange other = (MotionChange) obj;
		return motion.equals(other.motion) && mode == other.mode && ofVehicle == other.ofVehicle
			&& tickRange.equals(other.tickRange);
	}

	@Override
	public int hashCode() {
		return Objects.hash(motion, mode, ofVehicle, tickRange);
	}

	@Override
	public String toString() {
		return "MotionChange{motion=" + motion + ", mode=" + mode + ", ofVehicle=" + ofVehicle + ", tickRange=" + tickRange + "}";
	}
}

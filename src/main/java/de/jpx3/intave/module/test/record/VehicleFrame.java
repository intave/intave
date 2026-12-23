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

package de.jpx3.intave.module.test.record;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.share.PositionMoveRotation;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.ConnectionMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;
import io.netty.buffer.ByteBuf;

import java.util.List;
import java.util.Objects;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.*;

/** One mounted client tick. The enclosing MoveFrame always carries the rider's view. */
public final class VehicleFrame {
	static final StreamCodec<ByteBuf, ByteBuf, VehicleFrame> STREAM_CODEC =
		smartReflectionCodecBuilder(VehicleFrame.class)
			.field("start", PositionMoveRotation.STREAM_CODEC)
			.field("onGround", BOOLEAN)
			.field("riderId", INTEGER)
			.field("passengers", listCodecOf(INTEGER))
			.field("riderOnGround", BOOLEAN.nullable(BOOLEAN))
			.field("rotation", Rotation.STREAM_CODEC.nullable(BOOLEAN))
			.field("forward", FLOAT.nullable(BOOLEAN))
			.field("strafe", FLOAT.nullable(BOOLEAN))
			.field("jumpCharge", INTEGER.nullable(BOOLEAN))
			.build();

	private final PositionMoveRotation start;
	private final boolean onGround;
	private final int riderId;
	private final List<Integer> passengers;
	private final @Nullable Boolean riderOnGround;
	private final @Nullable Rotation rotation;
	private final @Nullable Float forward, strafe;
	private final @Nullable Integer jumpCharge;

	private VehicleFrame(PositionMoveRotation start, boolean onGround, int riderId, List<Integer> passengers,
		@Nullable Boolean riderOnGround, @Nullable Rotation rotation, @Nullable Float forward,
		@Nullable Float strafe, @Nullable Integer jumpCharge) {
		this.start = start;
		this.onGround = onGround;
		this.riderId = riderId;
		this.passengers = passengers;
		this.riderOnGround = riderOnGround;
		this.rotation = rotation;
		this.forward = forward;
		this.strafe = strafe;
		this.jumpCharge = jumpCharge;
	}

	static VehicleFrame capture(User user, Entity vehicle, @Nullable Boolean riderOnGround, @Nullable Integer jumpCharge) {
		MovementMetadata movement = user.meta().movement();
		return new VehicleFrame(
			new PositionMoveRotation(movement.position(), movement.mutableBaseMotionCopy(), movement.vehicleRotation()),
			movement.onGround(), user.player().getEntityId(), user.meta().connection().sittingOn(vehicle.entityId()),
			riderOnGround, null, null, null, jumpCharge
		);
	}

	VehicleFrame withSteering(float forward, float strafe) {
		return new VehicleFrame(start, onGround, riderId, passengers, riderOnGround, rotation, forward, strafe, jumpCharge);
	}

	VehicleFrame withMovement(Rotation rotation) {
		return new VehicleFrame(start, onGround, riderId, passengers, riderOnGround, rotation.copy(), forward, strafe, jumpCharge);
	}

	public boolean driving() {
		return rotation != null;
	}

	public @Nullable Rotation rotation() {
		return rotation;
	}

	public @Nullable Boolean riderOnGround() {
		return riderOnGround;
	}

	public PositionMoveRotation start() {
		return start;
	}

	public boolean onGround() {
		return onGround;
	}

	public @Nullable Float forward() {
		return forward;
	}

	public @Nullable Float strafe() {
		return strafe;
	}

	public @Nullable Integer jumpCharge() {
		return jumpCharge;
	}

	public int seatIndex() {
		return passengers.indexOf(riderId);
	}

	public void restorePassengers(User user, int vehicleId) {
		ConnectionMetadata connection = user.meta().connection();
		for (int passenger : passengers) {
			connection.noteMount(passenger == riderId ? user.player().getEntityId() : passenger, vehicleId);
		}
	}

	@Override
	public boolean equals(Object obj) {
		if (!(obj instanceof VehicleFrame)) return false;
		VehicleFrame other = (VehicleFrame) obj;
		return start.equals(other.start) && onGround == other.onGround && riderId == other.riderId
			&& passengers.equals(other.passengers) && Objects.equals(riderOnGround, other.riderOnGround)
			&& Objects.equals(rotation, other.rotation) && Objects.equals(forward, other.forward)
			&& Objects.equals(strafe, other.strafe) && Objects.equals(jumpCharge, other.jumpCharge);
	}

	@Override
	public int hashCode() {
		return Objects.hash(start, onGround, riderId, passengers,
			riderOnGround, rotation, forward, strafe, jumpCharge);
	}
}

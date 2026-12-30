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

package de.jpx3.intave.check.movement.update;

import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.user.meta.MovementMetadata;

import java.util.Objects;
import java.util.concurrent.locks.Lock;

public final class SetOrAddMotion extends TickAmbiguousUpdate {
  private final Motion motion;
  private final MotionUpdateMode mode;
  private final Integer vehicleId;
  private volatile CausalConstraint constraint;
  private volatile boolean corrected;
  private long sentBeforeTeleport = Long.MAX_VALUE;

  private SetOrAddMotion(Motion motion, MotionUpdateMode mode, Integer vehicleId, CausalConstraint constraint) {
    this.motion = motion.copy();
    this.mode = mode;
    this.vehicleId = vehicleId;
    this.constraint = constraint;
  }

  @Override
  public void applyTo(SimulationEnvironment environment) {
    // Entity.rideTick clears the rider's velocity independently of the vehicle.
    if (vehicleId == null && environment.simulatedVehicle() != null) {
      return;
    }
    if (vehicleId != null && (environment.vehicle() == null || environment.vehicle().entityId() != vehicleId)) {
      return;
    }
    switch (mode) {
      case ADD:
        environment.setBaseMotion(environment.mutableBaseMotionCopy().add(motion));
        break;
      case REPLACE_Y:
        environment.setBaseMotion(new Motion(environment.baseMotionX(), motion.motionY(), environment.baseMotionZ()));
        break;
      case REPLACE:
        environment.setBaseMotion(motion);
        break;
    }
  }

  public void activate(MovementMetadata movement) {
    Lock lock = movement.user().meta().connection().feedbackAndTeleportLock;
    lock.lock();
    try {
      if (corrected) return;
      constraint = CausalConstraint.openEnded(movement.currentTick(), movement.newSequenceNumber());
      movement.queueTickAmbiguousUpdate(this);
    } finally {
      lock.unlock();
    }
  }

  public void corrected() {
    corrected = true;
  }

  public boolean resetsPlayerMotion() {
    return vehicleId == null && mode == MotionUpdateMode.REPLACE && motion.isZero();
  }

  public long sentBeforeTeleport() {
    return sentBeforeTeleport;
  }

  public void setSentBeforeTeleport(long sequence) {
    sentBeforeTeleport = sequence;
  }

  @Override
  public CausalConstraint constraint() {
    return constraint;
  }

  public void setRunNotAfter(long notAfter) {
    constraint = constraint.notAfter(notAfter);
  }

  public void canNotRunAfterThisTick(SimulationEnvironment environment) {
    setRunNotAfter(environment.currentTick());
  }

  @Override
  public boolean expired(SimulationEnvironment environment) {
    return corrected || environment.activeSequence() >= constraint.sequenceNumber();
  }

  @Override
  public boolean possible(SimulationEnvironment environment) {
    return !expired(environment) && environment.currentTick() >= constraint.notBefore();
  }

  @Override
  public boolean canBePostponed(SimulationEnvironment environment) {
    return environment.currentTick() < constraint.notAfter();
  }

  @Override
  public boolean equals(Object obj) {
    if (!(obj instanceof SetOrAddMotion)) {
      return false;
    }
    SetOrAddMotion other = (SetOrAddMotion) obj;
    return mode == other.mode && Objects.equals(vehicleId, other.vehicleId)
      && motion.equals(other.motion)
      && constraint.equals(other.constraint);
  }

  @Override
  public int hashCode() {
    return Objects.hash(motion, constraint, mode, vehicleId);
  }

  @Override
  public String toString() {
    return "MotionUpdate{motion=" + motion + ", mode=" + mode + ", vehicleId=" + vehicleId + ", at=" + constraint + "}";
  }

  public static SetOrAddMotion replacement(Motion motion, MovementMetadata movement) {
    return new SetOrAddMotion(motion, MotionUpdateMode.REPLACE, null, CausalConstraint.openEnded(
      movement.currentTick(), movement.newSequenceNumber()));
  }

  public static SetOrAddMotion pendingOverride(Motion motion) {
    return pending(motion, MotionUpdateMode.REPLACE, null);
  }

  public static SetOrAddMotion pendingAddition(Motion motion) {
    return pending(motion, MotionUpdateMode.ADD, null);
  }

  public static SetOrAddMotion pendingForPlayer(Motion motion, MotionUpdateMode mode) {
    return pending(motion, mode, null);
  }

  public static SetOrAddMotion pendingForVehicle(Motion motion, MotionUpdateMode mode, int vehicleId) {
    return pending(motion, mode, vehicleId);
  }

  private static SetOrAddMotion pending(Motion motion, MotionUpdateMode mode, Integer vehicleId) {
    return new SetOrAddMotion(motion, mode, vehicleId,
      CausalConstraint.openEnded(Long.MAX_VALUE, Long.MAX_VALUE)
    );
  }
}

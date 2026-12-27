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

package de.jpx3.intave.module.tracker.entity;

import de.jpx3.intave.packet.wire.entity.EntityPositionPath;
import de.jpx3.intave.share.ClientMath;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.Rotation;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Deque;
import java.util.function.Predicate;

/** Position and rotation interpolation for the 26.3+ client's SteppedInterpolationHandler. */
final class SteppedEntityInterpolation {
  private final int interval;
  private final int interpolationSteps;
  private final boolean weighted;
  private final Deque<Step> steps = new ArrayDeque<>();
  private Step previous;
  private Position target = new Position();
  private Rotation targetRotation = Rotation.zero();
  private Rotation displayedRotation = Rotation.zero();
  private Position beforeSnap, snappedPosition;
  private Rotation beforeSnapRotation;
  private Predicate<Position> collisionFree;
  private float elapsed, remaining, remainingTicks;
  private float speed = 1f;

  SteppedEntityInterpolation(int interval) {
    this(interval, interval, false);
  }

  SteppedEntityInterpolation(int updateInterval, int interpolationSteps, boolean weighted) {
    this.interval = updateInterval;
    this.interpolationSteps = interpolationSteps;
    this.weighted = weighted;
  }

  boolean active() {
    return weighted ? remainingTicks > 0f : !steps.isEmpty();
  }

  Rotation rotation() {
    return active() ? targetRotation : displayedRotation;
  }

  Rotation displayedRotation() {
    return displayedRotation;
  }

  Position targetOr(Position current) {
    return active() ? target : current;
  }

  boolean hasPendingSnap() {
    return beforeSnap != null;
  }

  float remaining() {
    return weighted ? remainingTicks : remaining;
  }

  void setDisplayedRotation(Rotation rotation) {
    float yaw = Float.isFinite(rotation.yaw()) ? rotation.yaw() : displayedRotation.yaw();
    float pitch = Float.isFinite(rotation.pitch()) ? Math.max(-90f, Math.min(90f, rotation.pitch() % 360f)) : displayedRotation.pitch();
    displayedRotation = new Rotation(yaw, pitch);
  }

  void snap(Position current, Position end, Rotation rotation, Predicate<Position> collisionFree) {
    // A packet snap bypasses the handler. Vanilla reconciles that displacement on the following tick.
    if (active()) {
      if (beforeSnap == null) {
        beforeSnap = current;
        beforeSnapRotation = displayedRotation;
      }
      snappedPosition = end;
      this.collisionFree = collisionFree;
    }
    setDisplayedRotation(rotation);
  }

  private void reconcileSnap() {
    Motion shift = snappedPosition.subtractToMotion(beforeSnap);
    if (shift.lengthSquared() <= 1.0E-5f || !collisionFree.test(target.add(shift))) shift = Motion.newEmpty();
    Rotation turn = displayedRotation.subtract(beforeSnapRotation);
    target = target.add(shift);
    targetRotation = targetRotation.add(turn);
    previous.shift(shift, turn);
    for (Step step : steps) step.shift(shift, turn);
    beforeSnap = null;
    collisionFree = null;
  }

  private void cancel() {
    steps.clear();
    remaining = 0f;
    remainingTicks = 0f;
    beforeSnap = null;
    collisionFree = null;
  }

  void enqueue(Position current, EntityPositionPath path, Rotation rotation) {
    if (weighted && path.stepped() && path.startImmediately()) cancel();
    Position end = path.endPosition();
    boolean samePosition = target.equals(end);
    if (active()) {
      if (!weighted && samePosition && targetRotation.yaw() == rotation.yaw()
        && targetRotation.pitch() == rotation.pitch()) return;
    } else {
      previous = new Step(current, displayedRotation, 0f);
      // Spawns and snaps can change the displayed angles without queuing a step.
      targetRotation = displayedRotation;
      elapsed = 1f;
    }
    beforeSnap = null;
    collisionFree = null;

    if (samePosition || !path.stepped()) {
      append(end, rotation, interval);
    } else {
      boolean turns = targetRotation.yaw() != rotation.yaw() || targetRotation.pitch() != rotation.pitch();
      int total = 0, offset = 0;
      if (turns) {
        for (EntityPositionPath.Step step : path.steps()) total += step.tickOffset();
      }
      for (EntityPositionPath.Step step : path.steps()) {
        offset += step.tickOffset();
        float fraction = total == 0 ? 1f : (float) offset / total;
        Rotation angles = turns ? interpolateAngles(targetRotation, rotation, fraction) : rotation;
        append(step.position(), angles, step.tickOffset());
      }
    }
    target = end;
    targetRotation = rotation;
    remainingTicks = interpolationSteps;
  }

  private void append(Position position, Rotation rotation, float duration) {
    steps.addLast(new Step(position, rotation, duration));
    remaining += duration;
  }

  // Ridden animals take their heading from the rider. Only the unfinished position path carries over.
  MountInterpolation snapshot(Position position, Position origin) {
    List<Position> points = new ArrayList<>();
    List<Float> durations = new ArrayList<>();
    if (active()) {
      points.add(previous.position.immutable());
      for (Step step : steps) {
        points.add(step.position.immutable());
        durations.add(step.duration);
      }
    }
    int left = active() ? Math.max(1, (int) Math.ceil(remaining())) : 0;
    return new MountInterpolation(position, origin, target, left, points, durations, elapsed, remaining, speed, remainingTicks);
  }

  static SteppedEntityInterpolation resume(MountInterpolation state, boolean weighted) {
    SteppedEntityInterpolation queue = new SteppedEntityInterpolation(3, 3, weighted);
    queue.remainingTicks = state.remainingTicks > 0f ? state.remainingTicks : state.steps();
    if (state.path.isEmpty()) {
      // The original recordings only carry a straight segment and its remaining ticks.
      queue.previous = new Step(state.position(), Rotation.zero(), 0f);
      queue.elapsed = 1f;
      queue.appendTarget(state.target(), state.steps());
    } else {
      queue.previous = new Step(state.path.get(0), Rotation.zero(), 0f);
      for (int i = 0; i < state.durations.size(); i++) {
        queue.appendTarget(state.path.get(i + 1), state.durations.get(i));
      }
      queue.elapsed = state.elapsed;
      queue.remaining = state.remaining;
      queue.speed = state.speed;
    }
    return queue;
  }

  void appendTarget(Position end) {
    appendTarget(end, interval);
    remainingTicks = interpolationSteps;
  }

  private void appendTarget(Position end, float duration) {
    target = end.immutable();
    append(target, Rotation.zero(), duration);
  }

  void shiftPath(Motion motion) {
    target = target.add(motion);
    previous.position = previous.position.add(motion);
    for (Step step : steps) {
      step.position = step.position.add(motion);
    }
  }

  Position tick(float tickSpeed) {
    if (beforeSnap != null) reconcileSnap();
    if (weighted) return tickWeighted(tickSpeed);
    // Sample first. The client advances its fractional clock after placing the hitbox for this tick.
    while (active() && elapsed >= steps.getFirst().duration) {
      previous = steps.removeFirst();
      elapsed -= previous.duration;
    }
    Position sampled = target;
    Rotation angles = targetRotation;
    if (active()) {
      Step next = steps.getFirst();
      float fraction = elapsed / next.duration;
      sampled = lerpPosition(previous.position, next.position, fraction);
      angles = interpolateAngles(previous.rotation, next.rotation, fraction);
    }
    setDisplayedRotation(new Rotation(angles.yaw() % 360f, angles.pitch()));
    float targetSpeed = Math.max(remaining / interval, 1f);
    speed += (1f / interval) * (targetSpeed - speed);
    float advance = tickSpeed * speed;
    if (advance >= remaining) {
      advance = remaining;
      speed = 1f;
    }
    elapsed += advance;
    remaining -= advance;
    return sampled;
  }

  private Position tickWeighted(float tickSpeed) {
    if (remainingTicks <= 0f) return target;
    float advanceByWeight = tickSpeed * remaining / remainingTicks;
    remaining -= advanceByWeight;
    remainingTicks -= tickSpeed;
    while (!steps.isEmpty()) {
      Step step = steps.getFirst();
      float weight = step.duration;
      if (advanceByWeight < weight) {
        float fraction = advanceByWeight / weight;
        if (fraction > 0f) {
          previous = new Step(
            lerpPosition(previous.position, step.position, fraction),
            interpolateAngles(previous.rotation, step.rotation, fraction),
            0f);
        }
        step.duration -= advanceByWeight;
        if (remainingTicks > 0f) {
          setDisplayedRotation(new Rotation(previous.rotation.yaw() % 360f, previous.rotation.pitch()));
          return previous.position;
        }
        Step tail = steps.getLast();
        Position settled = tail.position;
        Rotation settledRotation = tail.rotation;
        cancel();
        setDisplayedRotation(new Rotation(settledRotation.yaw() % 360f, settledRotation.pitch()));
        return settled;
      }
      advanceByWeight -= weight;
      previous = new Step(step.position, step.rotation, 0f);
      steps.removeFirst();
    }
    Position finished = previous != null ? previous.position : target;
    Rotation finishedRotation = previous != null ? previous.rotation : targetRotation;
    cancel();
    setDisplayedRotation(new Rotation(finishedRotation.yaw() % 360f, finishedRotation.pitch()));
    return finished;
  }

  private static Position lerpPosition(Position start, Position end, float fraction) {
    return new Position(
      start.getX() + (end.getX() - start.getX()) * fraction,
      start.getY() + (end.getY() - start.getY()) * fraction,
      start.getZ() + (end.getZ() - start.getZ()) * fraction);
  }

  private static Rotation interpolateAngles(Rotation from, Rotation to, float fraction) {
    return new Rotation(from.yaw() + fraction * ClientMath.wrapAngleTo180_float(to.yaw() - from.yaw()),
      from.pitch() + fraction * (to.pitch() - from.pitch()));
  }

  private static final class Step {
    Position position;
    Rotation rotation;
    float duration;

    Step(Position position, Rotation rotation, float duration) {
      this.position = position;
      this.rotation = rotation;
      this.duration = duration;
    }

    void shift(Motion shift, Rotation turn) {
      position = position.add(shift);
      rotation = rotation.add(turn);
    }
  }
}

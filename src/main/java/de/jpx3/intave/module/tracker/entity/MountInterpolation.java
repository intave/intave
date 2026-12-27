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

import com.google.common.collect.ImmutableList;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import io.netty.buffer.ByteBuf;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

import static de.jpx3.intave.version.ProtocolVersions.*;

/** The mount travels at position, but the client reports target until the last step. */
public final class MountInterpolation {
  public static final StreamCodec<ByteBuf, ByteBuf, MountInterpolation> STREAM_CODEC =
    ByteBufStreamCodecs.smartReflectionCodecBuilder(MountInterpolation.class)
      .field("position", Position.STREAM_CODEC)
      .field("origin", Position.STREAM_CODEC)
      .field("target", Position.STREAM_CODEC)
      .field("steps", ByteBufStreamCodecs.INTEGER)
      .field("path", ByteBufStreamCodecs.listCodecOf(Position.STREAM_CODEC), Collections::emptyList)
      .field("durations", ByteBufStreamCodecs.listCodecOf(ByteBufStreamCodecs.FLOAT), Collections::emptyList)
      .field("elapsed", ByteBufStreamCodecs.FLOAT, () -> 1.0F)
      .field("remaining", ByteBufStreamCodecs.FLOAT, () -> 0.0F)
      .field("speed", ByteBufStreamCodecs.FLOAT, () -> 1.0F)
      .field("remainingTicks", ByteBufStreamCodecs.FLOAT, () -> 0.0F)
      .build();

  private final Position position;
  private final Position origin;
  private final Position target;
  private final int steps;
  final List<Position> path;
  final List<Float> durations;
  final float elapsed;
  final float remaining;
  final float speed;
  final float remainingTicks;

  MountInterpolation(Position position, Position origin, Position target, int steps, List<Position> path,
                     List<Float> durations, float elapsed, float remaining, float speed, float remainingTicks) {
    if ((!path.isEmpty() || !durations.isEmpty()) && path.size() != durations.size() + 1) {
      throw new IllegalArgumentException("Expected a starting point and one endpoint per duration");
    }
    this.position = position.immutable();
    this.origin = origin.immutable();
    this.target = target.immutable();
    this.steps = steps;
    this.path = ImmutableList.copyOf(path);
    this.durations = ImmutableList.copyOf(durations);
    this.elapsed = elapsed;
    this.remaining = remaining;
    this.speed = speed;
    this.remainingTicks = remainingTicks;
  }

  public static boolean supported(int protocol) {
    return protocol >= VER_1_21_2 && protocol <= VER_26_4_1;
  }

  public static MountInterpolation start(Position position, Position target) {
    return straight(position, target, 3);
  }

  static MountInterpolation straight(Position position, Position target, int steps) {
    return new MountInterpolation(position, position, target, steps, Collections.emptyList(), Collections.emptyList(),
      1f, steps, 1f, steps);
  }

  public MountInterpolation redirect(Position destination, boolean sameRotation, int protocol) {
    if (protocol >= VER_1_21_9 && sameRotation && target.equals(destination)) {
      return this;
    }
    if (protocol < VER_26_3) {
      return start(position, destination);
    }
    SteppedEntityInterpolation queue = SteppedEntityInterpolation.resume(this, protocol >= VER_26_4);
    queue.appendTarget(destination);
    return queue.snapshot(position, position);
  }

  public MountInterpolation step(User user, SimulationEnvironment environment) {
    int protocol = user.protocolVersion();
    Motion driven = origin.motionTo(position);
    if (protocol < VER_26_3) {
      return linearStep(user, environment, protocol, driven);
    }
    SteppedEntityInterpolation queue = SteppedEntityInterpolation.resume(this, protocol >= VER_26_4);
    if (driven.lengthSquared() > 1.0E-5F && Collision.nonePresent(user, environment,
      BoundingBox.fromPosition(user, environment, target.add(driven)))) {
      queue.shiftPath(driven);
    }
    Position next = queue.tick(user.meta().connection().relativeEntityTickSpeed());
    return queue.snapshot(next, next);
  }

  private MountInterpolation linearStep(User user, SimulationEnvironment environment, int protocol, Motion driven) {
    Position destination = target;
    if (protocol >= VER_1_21_5 && driven.lengthSquared() != 0.0D) {
      Position shifted = target.add(driven);
      // 1.21.5 moves the current bounding box by the target coordinates.
      BoundingBox bounds = protocol == VER_1_21_5
        ? BoundingBox.fromPosition(user, environment, position).offset(shifted.getX(), shifted.getY(), shifted.getZ())
        : BoundingBox.fromPosition(user, environment, shifted);
      if (Collision.nonePresent(user, environment, bounds)) {
        destination = shifted;
      }
    }
    Position next = position.add(position.motionTo(destination).multiply(1.0D / steps));
    return straight(next, destination, steps - 1);
  }

  public @Nullable MountInterpolation afterTravel(Position end) {
    if (!active()) {
      return null;
    }
    return new MountInterpolation(end, position, target, steps, path, durations, elapsed, remaining, speed, remainingTicks);
  }

  public Position position() {
    return position;
  }

  public Position target() {
    return target;
  }

  public boolean active() {
    return steps > 0;
  }

  public boolean startsPathAfter(@Nullable MountInterpolation previous) {
    if (previous == null) {
      return true;
    }
    // Older frames only have a step counter. New recordings also preserve queued redirects.
    return path.isEmpty() ? steps == 3 : !target.equals(previous.target);
  }

  @Override
  public boolean equals(Object obj) {
    if (!(obj instanceof MountInterpolation)) {
      return false;
    }
    MountInterpolation other = (MountInterpolation) obj;
    return position.equals(other.position) && origin.equals(other.origin) && target.equals(other.target)
      && steps == other.steps && path.equals(other.path) && durations.equals(other.durations)
      && Float.compare(elapsed, other.elapsed) == 0 && Float.compare(remaining, other.remaining) == 0
      && Float.compare(speed, other.speed) == 0 && Float.compare(remainingTicks, other.remainingTicks) == 0;
  }

  @Override
  public int hashCode() {
    return Objects.hash(position, origin, target, steps, path, durations, elapsed, remaining, speed, remainingTicks);
  }

  int steps() {
    return steps;
  }
}

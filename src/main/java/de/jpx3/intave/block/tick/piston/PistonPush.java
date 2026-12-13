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

package de.jpx3.intave.block.tick.piston;

import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.check.movement.environment.PostTickSimulation;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.player.collider.complex.SimulationResult;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.meta.MovementMetadata;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Entity.move(PISTON) has a signed, per-axis budget shared by every piston in the tick. */
public final class PistonPush {
  private final SimulationEnvironment player;
  private final double[] deltas = new double[3];
  private BoundingBox box;
  private boolean onGround, horizontalCollision, verticalCollision, moved;
  private Consumer<Motion> velocityChange;

  PistonPush(SimulationEnvironment player) {
    this.player = player;
    onGround = player.onGround();
    horizontalCollision = player.collidedHorizontally();
    verticalCollision = player.collidedVertically();
    // Use the client's float dimensions, including at strict sweep boundaries.
    double half = player.width() / 2.0;
    double x = player.positionX(), y = player.positionY(), z = player.positionZ();
    box = new BoundingBox(x - half, y, z - half, x + half, y + player.height(), z + half);
  }

  void block(Direction direction, List<BoundingBox> shape, PistonMovement.MovedBlock block) {
    if (shape.isEmpty()) return;
    if (block.slime() && shape.get(0).expand(
      direction.normalX() * 0.5, direction.normalY() * 0.5, direction.normalZ() * 0.5
    ).intersectsWith(box)) {
      // Vanilla sets velocity for the whole query, even outside the leading face.
      changeVelocity(direction.axis(), direction.axisDirection().offset(), 0);
    }
    sweep(direction, shape);

    if (block.honey() && direction.normalY() == 0 && onGround) {
      BoundingBox honey = shape.get(0);
      double x = honey.minX - 0.0625, z = honey.minZ - 0.0625;
      BoundingBox top = new BoundingBox(x, honey.maxY, z, x + 1, honey.minY + 1.5000010000000001, z + 1);
      if (top.intersectsWith(box)
        && (block.source().offset(direction).equals(player.mainSupportingBlockPos())
          || player.positionX() >= x && player.positionX() <= x + 1
          && player.positionZ() >= z && player.positionZ() <= z + 1)) {
        move(direction, direction, 0.5);
      }
    }
  }

  void head(Direction direction, List<BoundingBox> shape, BlockPosition retractingBase) {
    if (!sweep(direction, shape) || retractingBase == null) return;
    double x = retractingBase.getX(), y = retractingBase.getY(), z = retractingBase.getZ();
    BoundingBox base = new BoundingBox(x, y, z, x + 1, y + 1, z + 1);
    if (!base.intersectsWith(box)) return;

    Direction outward = direction.getOpposite();
    double overlap = overlap(outward, base, box);
    double depth = overlap + 0.01;
    double clipped = Math.min(overlap, 1.0) + 0.01;
    if (Math.abs(depth - clipped) < 0.01) {
      move(direction, outward, Math.min(depth, 0.5) + 0.01);
    }
  }

  private boolean sweep(Direction direction, List<BoundingBox> shape) {
    double depth = 0;
    for (BoundingBox part : shape) {
      int x = direction.normalX(), y = direction.normalY(), z = direction.normalZ();
      BoundingBox leading = new BoundingBox(
        x > 0 ? part.maxX : part.minX + x * 0.5,
        y > 0 ? part.maxY : part.minY + y * 0.5,
        z > 0 ? part.maxZ : part.minZ + z * 0.5,
        x < 0 ? part.minX : part.maxX + x * 0.5,
        y < 0 ? part.minY : part.maxY + y * 0.5,
        z < 0 ? part.minZ : part.maxZ + z * 0.5
      );
      if (leading.intersectsWith(box)) {
        depth = Math.max(depth, overlap(direction, leading, box));
        if (depth >= 0.5) break;
      }
    }
    if (depth <= 0) return false;
    move(direction, direction, Math.min(depth, 0.5) + 0.01);
    return true;
  }

  private static double overlap(Direction direction, BoundingBox surface, BoundingBox entity) {
    Direction.Axis axis = direction.axis();
    return direction.axisDirection().offset() > 0
      ? surface.max(axis) - entity.min(axis) : entity.max(axis) - surface.min(axis);
  }

  private void move(Direction pistonDirection, Direction direction, double distance) {
    Direction.Axis axis = direction.axis();
    int index = axis.ordinal();
    double previous = deltas[index];
    deltas[index] = Math.max(-0.51, Math.min(0.51, previous + distance * direction.axisDirection().offset()));
    double requested = deltas[index] - previous;
    if (Math.abs(requested) <= 1.0E-5F) return;

    double distanceToCheck = Math.abs(requested);
    BoundingBox query = box.expand(direction.normalX() * distanceToCheck,
      direction.normalY() * distanceToCheck, direction.normalZ() * distanceToCheck);
    BlockShape collider = Collision.shape(player.user(), player, query, pistonDirection);
    double actual = collider.allowedOffset(axis, box, requested);
    Motion offset = direction.normalMotion().copy().multiply(actual * direction.axisDirection().offset());
    box = box.offset(offset.motionX, offset.motionY, offset.motionZ);
    player.setPosition(player.position().add(offset));
    moved = true;

    boolean vertical = axis == Direction.Axis.Y_AXIS;
    horizontalCollision = !vertical && Math.abs(requested - actual) >= 1.0E-5F;
    verticalCollision = vertical && requested != actual;
    onGround = verticalCollision && requested < 0;
    player.checkSupportingBlock(onGround, offset);
    if (horizontalCollision || verticalCollision) {
      double restitution = player.user().meta().protocol().supportsMovementAttributes() && !player.isSneaking()
        ? player.user().meta().abilities().bounciness() : 0;
      changeVelocity(axis, 0, -restitution);
    }
  }

  private void changeVelocity(Direction.Axis axis, double value, double multiplier) {
    Consumer<Motion> change = motion -> changeAxis(motion, axis, value, multiplier);
    velocityChange = velocityChange == null ? change : velocityChange.andThen(change);
  }

  void applyAtTickEnd(MovementMetadata movement) {
    if (moved) {
      movement.setPosition(player.position());
      movement.setVerifiedLastPosition(player.position(), "piston block tick");
      movement.collidedHorizontally = horizontalCollision;
      movement.collidedVertically = verticalCollision;
      movement.onGround = movement.lastOnGround = onGround;
      movement.setMainSupportingBlockPos(player.mainSupportingBlockPos());
      movement.setOnGroundNoBlocks(player.onGroundNoBlocks());
    }
    if (velocityChange == null) return;
    Motion base = movement.mutableBaseMotionCopy();
    velocityChange.accept(base);
    movement.setBaseMotion(base);
    if (movement.postTickMotionCandidates().isEmpty()) return;
    List<PostTickSimulation> candidates = new ArrayList<>();
    for (PostTickSimulation candidate : movement.postTickMotionCandidates()) {
      Motion velocity = candidate.motion();
      velocityChange.accept(velocity);
      candidates.add(candidate.withMotion(velocity));
    }
    movement.setPostTickMotionCandidates(candidates);
  }

  SimulationResult result(PistonTick tick, SimulationResult travel, Position travelEnd) {
    if (!moved && velocityChange == null) return travel;
    Motion offset = travel.offsetMotion().copy().add(travelEnd.motionTo(player.position()));
    return travel.withPistonPush(offset, onGround, horizontalCollision, verticalCollision,
      new Impact(tick, travel, travelEnd, velocityChange, player.mainSupportingBlockPos(), player.onGroundNoBlocks()));
  }

  /** The packet includes the displacement, but travel drag precedes the change in velocity. */
  public static final class Impact {
    private final PistonTick tick;
    private final SimulationResult travel;
    private final Position travelEnd;
    private final Consumer<Motion> velocityChange;
    private final BlockPosition support;
    private final boolean noBlocks;

    private Impact(PistonTick tick, SimulationResult travel, Position travelEnd, Consumer<Motion> velocityChange,
                   BlockPosition support, boolean noBlocks) {
      this.tick = tick;
      this.travel = travel;
      this.travelEnd = travelEnd;
      this.velocityChange = velocityChange;
      this.support = support;
      this.noBlocks = noBlocks;
    }

    public boolean appliesTo(SimulationEnvironment environment) {
      return environment.pistonTick() == tick;
    }

    public SimulationEnvironment travelView(SimulationEnvironment environment) {
      return environment.mutableViewBeforePush(travelEnd, travel, environment.pistonTick());
    }

    public Motion travelOffset() {
      return travel.offsetMotion();
    }

    public void apply(SimulationEnvironment environment, Motion velocity) {
      if (velocityChange != null) velocityChange.accept(velocity);
      environment.setBoundingBox(BoundingBox.fromPosition(environment.user(), environment, environment.position()));
      environment.setMainSupportingBlockPos(support);
      environment.setOnGroundNoBlocks(noBlocks);
    }
  }

  private static void changeAxis(Motion motion, Direction.Axis axis, double value, double multiplier) {
    double updated = value + motion.partialMotionIn(axis) * multiplier;
    switch (axis) {
      case X_AXIS: motion.setMotionX(updated); break;
      case Y_AXIS: motion.setMotionY(updated); break;
      case Z_AXIS: motion.setMotionZ(updated); break;
    }
  }
}

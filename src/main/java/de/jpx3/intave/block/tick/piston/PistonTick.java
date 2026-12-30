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

import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.player.collider.complex.SimulationResult;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.meta.MovementMetadata;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable collision state shared by all searches for a single explicit client tick. */
public final class PistonTick {
  public static final PistonTick EMPTY = new PistonTick(Collections.emptyList());
  private final List<PistonMovement> movements;

  private PistonTick(List<PistonMovement> movements) {
    this.movements = movements;
  }

  public PistonTick start(PistonMovement movement) {
    List<PistonMovement> next = new ArrayList<>(movements.size() + 1);
    for (PistonMovement active : movements) {
      // A reversal finalizes the previous head before the new event is installed.
      if (!active.base().equals(movement.base())) next.add(active);
    }
    next.add(movement);
    return new PistonTick(next);
  }

  public boolean replaces(int x, int y, int z) {
    return collisionAt(x, y, z) != null;
  }

  /** Null leaves the packet block intact. An empty shape means a vacated cell. */
  public @Nullable BlockShape collisionAt(int x, int y, int z) {
    for (int i = movements.size() - 1; i >= 0; i--) {
      BlockShape shape = movements.get(i).collisionAt(x, y, z);
      if (shape != null) return shape;
    }
    return null;
  }

  public List<BlockShape> collisionShapes(BoundingBox query, Direction noClip) {
    if (movements.isEmpty()) return Collections.emptyList();
    List<BlockShape> shapes = new ArrayList<>();
    for (PistonMovement movement : movements) movement.collectShapes(query, noClip, shapes);
    return shapes;
  }

  private boolean canPush(SimulationEnvironment environment) {
    MovementMetadata movement = environment.user().meta().movement();
    return !environment.isInVehicle() && !movement.awaitTeleport && !movement.awaitOutgoingTeleport
      && !environment.user().meta().abilities().inGameMode(GameMode.SPECTATOR);
  }

  /** From 26.3 the client ticks block entities between player travel and sendChanges. */
  public SimulationResult beforeSend(SimulationEnvironment environment, SimulationResult travel) {
    if (!environment.user().meta().protocol().sendsMovementAfterBlockEntities() || !canPush(environment)) return travel;
    Position end = environment.verifiedLastPosition().add(travel.offsetMotion());
    return pushAll(environment, end, travel).result(this, travel, end);
  }

  private PistonPush pushAll(SimulationEnvironment environment, Position end, @Nullable SimulationResult travel) {
    // Only the scratch view sees intermediate geometry. Later block entities collide
    // with earlier ones at their new positions, even on their last step.
    List<PistonMovement> current = movements.size() > 1 ? new ArrayList<>(movements) : null;
    PistonTick shapes = current == null ? this : new PistonTick(current);
    SimulationEnvironment local = environment.mutableViewBeforePush(end, travel, shapes);
    if (travel != null) local.checkSupportingBlock(travel.onGround(), travel.offsetMotion());
    PistonPush push = new PistonPush(local);
    for (int i = 0; i < movements.size(); i++) {
      PistonMovement piston = movements.get(i);
      piston.push(push);
      if (current != null && i + 1 < movements.size()) {
        current.set(i, piston.advance());
      }
    }
    return push;
  }

  /** Only the actual tick-end packet advances this clock, including on idle ticks. */
  public void finish(MovementMetadata movement, boolean alreadySimulated) {
    if (!alreadySimulated && canPush(movement)) {
      pushAll(movement, movement.position(), null).applyAtTickEnd(movement);
    }
    List<PistonMovement> next = new ArrayList<>(movements.size());
    for (PistonMovement piston : movements) {
      if (!piston.lastStep()) next.add(piston.advance());
    }
    movement.pistonTick = next.isEmpty() ? EMPTY : new PistonTick(next);
  }
}

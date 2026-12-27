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

package de.jpx3.intave.world.raytrace;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.check.movement.environment.PostTickSimulation;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.check.movement.update.SetOrAddMotion;
import de.jpx3.intave.check.movement.update.TickAmbiguousUpdate;
import de.jpx3.intave.item.ItemStack.AttackRange;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.MovingObjectPosition;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.AbilityMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.locks.Lock;

import static de.jpx3.intave.world.raytrace.Raytrace.RangeResult.IN_RANGE;
import static de.jpx3.intave.world.raytrace.Raytrace.RangeResult.OUT_OF_RANGE;

/** The client can pick with one item, then change slots before checking the hit with the held item. */
public final class ItemAttackRay {
  private final AttackRange held;
  private final AttackRange[] pickRanges;
  private final double attributeReach;
  private final boolean creative;
  private final boolean tryBothModes;
  private final float headYaw;
  private final List<RawVector3d> motions = new ArrayList<>();

  public static @Nullable ItemAttackRay capture(
    User user, @Nullable AttackRange held, @Nullable AttackRange previous, double attributeReach
  ) {
    AttackRange primary = held == AttackRange.STANDARD ? previous : held;
    if (primary == null) {
      return null;
    }
    AttackRange[] picks = previous == null || previous == primary
      ? new AttackRange[]{primary} : new AttackRange[]{primary, previous};
    return new ItemAttackRay(user, held, attributeReach, picks);
  }

  private ItemAttackRay(User user, AttackRange held, double attributeReach, AttackRange[] pickRanges) {
    this.held = held;
    this.pickRanges = pickRanges;
    this.attributeReach = attributeReach;
    AbilityMetadata abilities = user.meta().abilities();
    creative = abilities.inGameMode(GameMode.CREATIVE);
    tryBothModes = abilities.hasPendingAttackRangeChange();
    MovementMetadata movement = user.meta().movement();
    // Player.aiStep updates head yaw after picking. The click's pitch arrives with the next movement.
    headYaw = movement.rotationYaw;
    motions.add(new RawVector3d(movement.baseMotionX(), movement.baseMotionY(), movement.baseMotionZ()));
    for (PostTickSimulation candidate : movement.postTickMotionCandidates()) {
      motions.add(candidate.motion().toRawVector3d());
    }
    includePendingVelocity(user, movement);
  }

  private void includePendingVelocity(User user, MovementMetadata movement) {
    Lock lock = user.meta().connection().feedbackAndTeleportLock;
    lock.lock();
    try {
      List<SetOrAddMotion> updates = new ArrayList<>();
      for (TickAmbiguousUpdate update : movement.allTickAmbiguousUpdates()) {
        if (update instanceof SetOrAddMotion && update.possible(movement)) {
          updates.add((SetOrAddMotion) update);
        }
      }
      if (updates.isEmpty()) {
        return;
      }
      Collections.sort(updates);
      // The client may have applied a prefix of the velocity packets before picking.
      int initialCount = motions.size();
      for (int i = 0; i < initialCount; i++) {
        SimulationEnvironment view = movement.mutableView();
        view.setBaseMotion(motions.get(i).toMotion());
        for (SetOrAddMotion update : updates) {
          update.applyTo(view);
          motions.add(view.mutableBaseMotionCopy().toRawVector3d());
        }
      }
    } finally {
      lock.unlock();
    }
  }

  public boolean usesPreviousSpearReach() {
    return held == AttackRange.STANDARD;
  }

  public double hitboxMargin() {
    return pickRanges[0].hitboxMargin();
  }

  public double maximumReach(float pitch) {
    double reach = pickRanges[0].maximumReach(attributeReach, creative);
    if (tryBothModes) {
      reach = Math.max(reach, pickRanges[0].maximumReach(attributeReach, !creative));
    }
    if (usesPreviousSpearReach()) {
      double forward = forwardMovement(RawVector3d.fromRotation(headYaw, pitch));
      return Math.max(attributeReach, reach + forward);
    }
    return reach;
  }

  private double forwardMovement(RawVector3d look) {
    double forward = 0;
    for (RawVector3d motion : motions) {
      forward = Math.max(forward, motion.dotProduct(look));
    }
    return forward;
  }

  public Raytrace trace(User user, BoundingBox target, Position origin, Raytracing.EyeHeights heights, double expansion) {
    RawVector3d look = RawVector3d.fromRotation(headYaw, user.meta().movement().rotationPitch);
    for (int i = 0; i < heights.count(); i++) {
      Position eye = origin.add(0, heights.at(i), 0);
      Raytrace result = pickForMode(user, target, eye, look, expansion, creative);
      if (result == null && tryBothModes) {
        result = pickForMode(user, target, eye, look, expansion, !creative);
      }
      if (result != null) {
        return result;
      }
    }

    return traceOrdinaryPick(user, target, origin, heights, expansion);
  }

  private Raytrace traceOrdinaryPick(
    User user, BoundingBox target, Position origin, Raytracing.EyeHeights heights, double expansion
  ) {
    MovementMetadata movement = user.meta().movement();
    // The held item's distance check still applies when LocalPlayer falls back to the ordinary crosshair ray.
    Raytrace ordinary = Raytracing.doubleMDFBlockConstraintEntityRaytrace(
      user, target, origin.getX(), origin.getY(), origin.getZ(), movement.lastRotationYaw, movement.rotationYaw,
      movement.rotationPitch, Math.max(0, expansion - held.hitboxMargin()), false, attributeReach, heights
    );
    if (ordinary.missed()) {
      return ordinary;
    }
    double distance = ordinary.reach();
    boolean allowed = distance <= attributeReach
      && (held.allowsHit(distance, creative) || (tryBothModes && held.allowsHit(distance, !creative)));
    if (!allowed && distance <= maximumReach(movement.rotationPitch)) {
      return new Raytrace(ordinary.from(), null, Raytrace.MISS_DISTANCE);
    }
    return new Raytrace(ordinary.from(), ordinary.to(), distance, allowed ? IN_RANGE : OUT_OF_RANGE);
  }

  private @Nullable Raytrace pickForMode(
    User user, BoundingBox target, Position eye, RawVector3d look, double expansion, boolean creative
  ) {
    for (AttackRange range : pickRanges) {
      Position hit = pick(user, target, eye, look, expansion, creative, range);
      if (hit == null) {
        continue;
      }
      double distance = eye.distance(hit);
      if (held.allowsHit(distance, creative)) {
        return new Raytrace(eye, hit, distance, IN_RANGE);
      }
    }
    return null;
  }

  private @Nullable Position pick(
    User user, BoundingBox target, Position eye, RawVector3d look, double expansion, boolean creative, AttackRange range
  ) {
    Position start = eye.add(look.scale(range.minimum(creative)));
    Position end = eye.add(look.scale(range.maximum(creative) + forwardMovement(look)));
    BoundingBox searchBox = target.grow(Math.max(range.hitboxMargin(), expansion));
    if (!searchBox.contains(start) && !searchBox.clip(start, end).isPresent()) {
      return null;
    }
    end = clipBlocks(user, eye, end);
    if (eye.distanceSquared(end) < eye.distanceSquared(start)) {
      return null;
    }

    double margin = range.hitboxMargin();
    BoundingBox box = expansion > margin ? target.grow(expansion - margin) : target;
    Position hit = box.contains(start) ? start : box.clip(start, end).orElse(null);
    if (hit != null || margin == 0) {
      return hit;
    }

    // ProjectileUtil projects a margin-only hit back onto the real surface before checking distance.
    Position outside = searchBox.clip(start, end).orElse(null);
    if (outside == null) {
      return null;
    }
    return box.clip(outside, clipBlocks(user, outside, box.center())).orElse(null);
  }

  private Position clipBlocks(User user, Position from, Position to) {
    MovingObjectPosition block = Raytracing.blockRayTrace(user, from.toNativeVec(), to.toNativeVec());
    return block == null || block.hitVec == null ? to : block.hitVec.toPosition();
  }
}

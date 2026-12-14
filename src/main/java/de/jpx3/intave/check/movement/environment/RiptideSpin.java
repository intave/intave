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

package de.jpx3.intave.check.movement.environment;

import de.jpx3.intave.math.SinusCache;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.ClientMath;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.user.meta.ProtocolMetadata;

public final class RiptideSpin {
  public static final double GROUND_LIFT = 1.1999999F;
  private enum Phase { PENDING, LAUNCHED, SPINNING, ENDED }

  private final Phase phase;
  private final int level;
  private final long launchTick;
  private final double lift;

  public RiptideSpin(int level, long launchTick) {
    this(Phase.PENDING, level, launchTick, 0.0D);
  }

  private RiptideSpin(Phase phase, int level, long launchTick, double lift) {
    this.phase = phase;
    this.level = level;
    this.launchTick = launchTick;
    this.lift = lift;
  }

  public boolean pending() {
    return phase == Phase.PENDING;
  }

  public boolean launching(long tick) {
    return phase == Phase.LAUNCHED && tick == launchTick;
  }

  public boolean expired(long tick) {
    return tick - launchTick >= 20 || pending() && tick != launchTick;
  }

  public RiptideSpin afterLaunch(double displacement) {
    return new RiptideSpin(Phase.LAUNCHED, level, launchTick, displacement);
  }

  public double lift(long tick) {
    return launching(tick) ? lift : 0.0D;
  }

  // TridentItem.releaseUsing normalizes the float vector before adding it to existing velocity.
  public void push(SimulationEnvironment environment, Motion motion) {
    int protocol = environment.user().protocolVersion();
    boolean modern = protocol >= ProtocolMetadata.VER_1_21_11;
    boolean rounded = protocol >= ProtocolMetadata.VER_26_4;
    float yaw = environment.rotationYaw() * (float) (Math.PI / 180.0D);
    float pitch = environment.rotationPitch() * (float) (Math.PI / 180.0D);
    float cosPitch = modern ? SinusCache.modernCos(pitch, rounded) : ClientMath.cos(pitch);
    float x = -(modern ? SinusCache.modernSin(yaw, rounded) : ClientMath.sin(yaw)) * cosPitch;
    float y = -(modern ? SinusCache.modernSin(pitch, rounded) : ClientMath.sin(pitch));
    float z = (modern ? SinusCache.modernCos(yaw, rounded) : ClientMath.cos(yaw)) * cosPitch;
    float strength = 1.5F + (level - 1) * 0.75F;
    float scale = strength / (float) Math.sqrt(x * x + y * y + z * z);
    motion.add(x * scale, y * scale, z * scale);
  }

  // LivingEntity.checkAutoSpinAttack runs after travel and block effects, before ordinary pushes.
  public void checkContact(SimulationEnvironment environment, BoundingBox end, Motion motion) {
    if (pending() || phase == Phase.ENDED || expired(environment.currentTick())) return;
    BoundingBox start = BoundingBox.fromPosition(environment.user(), environment,
      environment.verifiedLastPositionX(), environment.travelStartY(), environment.verifiedLastPositionZ());
    BoundingBox swept = start.union(end);
    boolean empty = true;
    for (Entity entity : environment.user().meta().connection().tracedEntities()) {
      if (!entity.tracingEnabled() || !entity.hasTypeData() || !swept.intersectsWith(entity.boundingBox())) continue;
      empty = false;
      if (entity.typeData().isLivingEntity()) {
        motion.multiply(-0.2D);
        finishTravel(environment, true);
        return;
      }
    }
    finishTravel(environment, empty && environment.collidedHorizontally());
  }

  private void finishTravel(SimulationEnvironment environment, boolean ended) {
    // Keep the modeled release until expiry so a hit doesn't restore the fallback allowance.
    if (ended || phase == Phase.LAUNCHED) {
      environment.setRiptideSpin(new RiptideSpin(ended ? Phase.ENDED : Phase.SPINNING, level, launchTick, 0.0D));
    }
  }
}

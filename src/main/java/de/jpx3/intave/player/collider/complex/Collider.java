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

package de.jpx3.intave.player.collider.complex;

import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.user.User;

import static de.jpx3.intave.version.ProtocolVersions.VER_1_16_4;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_20_5;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_5;

public interface Collider {
  SimulationResult collide(
    User user,
    SimulationEnvironment environment,
    Motion motion,
    double positionX, double positionY, double positionZ,
    boolean inWeb
  );

  default boolean backOffFromEdge(User user, SimulationEnvironment environment, Motion motion) {
    if (!environment.isSneaking() || (motion.motionX == 0.0 && motion.motionZ == 0.0)) {
      return false;
    }
    int protocol = user.protocolVersion();
    if (protocol >= VER_1_16_4 && environment.flying()) {
      return false;
    }

    BoundingBox box = environment.boundingBox();
    BoundingBox support;
    if (protocol >= VER_1_20_5) {
      if (motion.motionY > 0.0 || environment.isInVehicle()) {
        return false;
      }
      // The client probes the space below the feet, even when the player is shorter than a step.
      float stepHeight = (float) environment.stepHeight();
      boolean insetProbe = protocol >= VER_1_21_5;
      double inset = insetProbe ? 1.0E-7 : 0.0;
      double epsilon = insetProbe ? 1.0E-7 : 1.0E-5F;
      if (!environment.onGround()) {
        double fallen = environment.fallDistance();
        // Fall distance changed from float to double in 1.21.5.
        double remaining = protocol >= VER_1_21_5 ? stepHeight - fallen : stepHeight - (float) fallen;
        if (remaining <= 0.0) {
          return false;
        }
        BoundingBox belowFeet = new BoundingBox(box.minX + inset, box.minY - remaining - epsilon, box.minZ + inset,
          box.maxX - inset, box.minY, box.maxZ - inset);
        if (Collision.nonePresent(user, environment, belowFeet)) {
          return false;
        }
      }
      support = new BoundingBox(box.minX + inset, box.minY - stepHeight - epsilon, box.minZ + inset,
        box.maxX - inset, box.minY, box.maxZ - inset);
    } else {
      if (!environment.onGround()) {
        return false;
      }
      support = box.offset(0.0, -environment.stepHeight(), 0.0);
    }

    double x = motion.motionX;
    double z = motion.motionZ;
    double reduction = 0.05;
    double stepX = Math.signum(x) * reduction;
    double stepZ = Math.signum(z) * reduction;
    while (x != 0.0 && Collision.nonePresent(user, environment, support.offset(x, 0.0, 0.0))) {
      x = Math.abs(x) <= reduction ? 0.0 : x - stepX;
    }
    while (z != 0.0 && Collision.nonePresent(user, environment, support.offset(0.0, 0.0, z))) {
      z = Math.abs(z) <= reduction ? 0.0 : z - stepZ;
    }
    while (x != 0.0 && z != 0.0 && Collision.nonePresent(user, environment, support.offset(x, 0.0, z))) {
      x = Math.abs(x) <= reduction ? 0.0 : x - stepX;
      z = Math.abs(z) <= reduction ? 0.0 : z - stepZ;
    }
    boolean reduced = x != motion.motionX || z != motion.motionZ;
    motion.motionX = x;
    motion.motionZ = z;
    return reduced;
  }
}

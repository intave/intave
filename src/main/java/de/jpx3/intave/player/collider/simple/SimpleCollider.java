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

package de.jpx3.intave.player.collider.simple;

import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.user.User;

public interface SimpleCollider {
  @Deprecated
  SimpleColliderResult collide(
    User user, BoundingBox boundingBox,
    double motionX, double motionY, double motionZ
  );

  SimpleColliderResult collide(
    User user, SimulationEnvironment environment,
    BoundingBox boundingBox, Motion motion
  );
}

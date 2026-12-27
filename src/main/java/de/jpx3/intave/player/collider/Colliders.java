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

package de.jpx3.intave.player.collider;

import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.player.collider.complex.*;
import de.jpx3.intave.player.collider.simple.SimpleCollider;
import de.jpx3.intave.player.collider.simple.SimpleColliderResult;
import de.jpx3.intave.player.collider.simple.UniversalSimpleCollider;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import de.jpx3.intave.version.ProtocolVersions;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import static de.jpx3.intave.version.ProtocolVersions.VER_1_8;

public final class Colliders {
  private static final Collider V7_COMPLEX_COLLIDER;
  private static final Collider V8_COMPLEX_COLLIDER;
  private static final Collider V14_COMPLEX_COLLIDER;
  private static final Collider V21_COMPLEX_COLLIDER;
  private static final SimpleCollider UNIVERSAL_SIMPLE_COLLIDER;

  private Colliders() {
  }

  static {
    V7_COMPLEX_COLLIDER = new v8Collider(false);
    V8_COMPLEX_COLLIDER = new v8Collider();
    V14_COMPLEX_COLLIDER = new v14Collider();
    V21_COMPLEX_COLLIDER = new v21Collider();
    UNIVERSAL_SIMPLE_COLLIDER = new UniversalSimpleCollider();
  }

  public static Collider suitableComplexColliderProcessorFor(User user) {
    ProtocolMetadata clientData = user.meta().protocol();
    if (clientData.protocolVersion() >= ProtocolVersions.VER_1_21) {
      return V21_COMPLEX_COLLIDER;
//      return V14_COMPLEX_COLLIDER;
    } else if (clientData.applyModernCollider()) {
      return V14_COMPLEX_COLLIDER;
    } else if (clientData.protocolVersion() >= VER_1_8) {
      return V8_COMPLEX_COLLIDER;
    } else {
      return V7_COMPLEX_COLLIDER;
    }
  }

  public static SimpleCollider suitableSimpleColliderProcessorFor(User user) {
    return UNIVERSAL_SIMPLE_COLLIDER;
  }

  public static Collider anyCollider() {
    return V8_COMPLEX_COLLIDER;
  }

  public static SimpleCollider anySimpleCollider() {
    return UNIVERSAL_SIMPLE_COLLIDER;
  }

  public static SimulationResult collision(
    User user, SimulationEnvironment environment,
    Motion motion, boolean inWeb,
    double positionX, double positionY, double positionZ
  ) {
    Motion travelMotion = motion.copy();

    // Apply motion multiplier
    Vector motionMultiplier = environment.motionMultiplier();
    if (motionMultiplier != null) {
      motion.motionX *= motionMultiplier.getX();
      motion.motionY *= motionMultiplier.getY();
      motion.motionZ *= motionMultiplier.getZ();
    }

    SimulationResult result = user.collider().collide(
      user, environment, motion, positionX, positionY, positionZ, inWeb
    );
    boolean activeFlight = environment.flying() && !environment.isInVehicle();
    if (activeFlight && (motionMultiplier != null || inWeb)) {
      // Player.travel restores the Y value saved before Entity.move applies a
      // web/stuck multiplier. Entity.move itself clears the other velocity axes.
      return result.withActualMotion(new Motion(0.0D, travelMotion.motionY, 0.0D));
    }
    return result;
  }

  public static SimpleColliderResult simplifiedCollision(
    Player player,
    SimulationEnvironment environment,
    double positionX, double positionY, double positionZ,
    double motionX, double motionY, double motionZ
  ) {
    User user = UserRepository.userOf(player);
    BoundingBox boundingBox = BoundingBox.fromPosition(user, environment, positionX, positionY, positionZ);
    SimpleCollider simpleCollider = user.simplifiedCollider();
    return simpleCollider.collide(user, environment, boundingBox, Motion.of(motionX, motionY, motionZ));
  }
}

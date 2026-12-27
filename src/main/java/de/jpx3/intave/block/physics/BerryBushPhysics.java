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

package de.jpx3.intave.block.physics;

import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;
import de.jpx3.intave.version.MinecraftVersion;
import org.bukkit.Material;

import java.util.Collections;
import java.util.List;

final class BerryBushPhysics implements BlockPhysic {
  private static final RawVector3d MOTION_MULTIPLIER = new RawVector3d(0.8f, 0.75, 0.8f);
  private List<Material> material;
  private boolean supported;

  @Override
  public void setupFor(MinecraftVersion serverVersion) {
    Material sweetBerryBush = Material.getMaterial("SWEET_BERRY_BUSH");
    material = Collections.singletonList(sweetBerryBush);
    supported = sweetBerryBush != null;
  }

  @Override
  public Motion entityInside(
    User user, SimulationEnvironment environment,
    BlockPosition location, Position from,
    Motion motion, boolean insideBlockOrTooFast
  ) {
    environment.setMotionMultiplier(MOTION_MULTIPLIER);
    return null;
  }

  @Override
  public boolean supportedOnServerVersion() {
    return supported;
  }

  @Override
  public List<Material> applicableMaterials() {
    return material;
  }
}

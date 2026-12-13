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

package de.jpx3.intave.block.collision.modifier;

import de.jpx3.intave.block.collision.CollisionOrigin;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.user.User;
import org.bukkit.Material;

import java.util.Arrays;

abstract class CollisionModifier {
  private Material[] materials;

  protected CollisionModifier() {}

  protected CollisionModifier(Material... materials) {
    this.materials = materials;
  }

  public abstract BlockShape modify(
    User user, SimulationEnvironment environment, BoundingBox userBox,
    int posX, int posY, int posZ, BlockShape shape, CollisionOrigin type
  );

  public BlockShape imaginaryBlockShape(
    Material type, User user, SimulationEnvironment environment,
    int posX, int posY, int posZ, int data
  ) {
    return null;
  }

  public boolean matches(Material material) {
    return Arrays.asList(materials).contains(material);
  }
}

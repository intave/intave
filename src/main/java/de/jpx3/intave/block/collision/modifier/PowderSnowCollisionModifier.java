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

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.collision.CollisionOrigin;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.item.EquipmentSlot;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.user.User;
import org.bukkit.Material;

public final class PowderSnowCollisionModifier extends CollisionModifier {
  private static final MinecraftKey LEATHER_BOOTS = MinecraftKey.withDefaultNamespace("leather_boots");
  private static final BlockShape FALLING_SHAPE = BoundingBox.originFromX16(0.0, 0.0, 0.0, 16.0, 0.9F * 16.0, 16.0);

  @Override
  public BlockShape modify(
    User user, SimulationEnvironment environment, BoundingBox userBox,
    int posX, int posY, int posZ, BlockShape shape, CollisionOrigin type
  ) {
    return collisionShape(user, environment, posX, posY, posZ);
  }

  public static BlockShape collisionShape(
    User user,
    SimulationEnvironment environment,
    int posX,
    int posY,
    int posZ
  ) {
    return localCollisionShape(user, environment, posY).contextualized(posX, posY, posZ);
  }

  public static BlockShape localCollisionShape(@Nullable User user, SimulationEnvironment environment, int posY) {
    if (environment.fallDistance() > 2.5) {
      return FALLING_SHAPE;
    }
    if (user != null && canWalkOnPowderSnow(user)
      && environment.verifiedLastPositionY() > (double) posY + 1 - (double) 1.0E-5F
      && !environment.isSneaking()) {
      return BlockShapes.originCube();
    }
    return BlockShapes.emptyShape();
  }

  public static boolean canWalkOnPowderSnow(User user) {
    return user.meta().inventory().hasEquipped(EquipmentSlot.FEET, LEATHER_BOOTS);
  }

  @Override
  public boolean matches(Material material) {
    return material.name().contains("POWDER_SNOW");
  }
}

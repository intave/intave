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

import de.jpx3.intave.block.access.VolatileBlockAccess;
import de.jpx3.intave.block.collision.CollisionOrigin;
import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.module.tracker.entity.StriderEntity;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.ClientMath;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import org.bukkit.Material;

/** LiquidBlock.getCollisionShape: a strider walks on lava. */
public final class LavaCollisionModifier extends CollisionModifier {
  private static final double HEIGHT = 0.5D;
  private static final BlockShape SURFACE = BoundingBox.originFromX16(0.0D, 0.0D, 0.0D, 16.0D, 16.0D * HEIGHT, 16.0D);

  @Override
  public BlockShape modify(
    User user, SimulationEnvironment environment, BoundingBox userBox,
    int posX, int posY, int posZ, BlockShape shape, CollisionOrigin type
  ) {
    if (!(environment.mount() instanceof StriderEntity) || !isAbove(environment.boundingBox().minY, posY)) {
      return shape;
    }
    Fluid lava = VolatileBlockAccess.fluidAccess(user, posX, posY, posZ);
    boolean surface = lava.isOfLava() && lava.isSource() && !VolatileBlockAccess.fluidAccess(user, posX, posY + 1, posZ).isOfLava();
    return surface ? SURFACE.contextualized(posX, posY, posZ) : BlockShapes.emptyShape();
  }

  // CollisionContext.isAbove
  private static boolean isAbove(double feet, int blockY) {
    return feet > blockY + HEIGHT - (double) 1.0E-5F;
  }

  /** Strider.floatStrider: a strider in lava either stands on it, which this returns, or rises. */
  public static boolean floatStrider(User user, Position strider, Motion velocity) {
    int x = ClientMath.floor(strider.getX()), y = ClientMath.floor(strider.getY()), z = ClientMath.floor(strider.getZ());
    if (isAbove(strider.getY(), y) && !VolatileBlockAccess.fluidAccess(user, x, y + 1, z).isOfLava()) {
      return true;
    }
    velocity.multiply(0.5D);
    velocity.motionY += 0.05D;
    return false;
  }

  @Override
  public boolean matches(Material material) {
    return "LAVA".equals(material.name()) || "STATIONARY_LAVA".equals(material.name());
  }
}

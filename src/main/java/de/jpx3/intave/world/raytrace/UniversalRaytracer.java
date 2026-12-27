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

import de.jpx3.intave.block.access.VolatileBlockAccess;
import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.shape.BlockClip;
import de.jpx3.intave.block.shape.BlockRaytrace;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import de.jpx3.intave.version.ProtocolVersions;
import de.jpx3.intave.world.WorldHeight;
import org.bukkit.World;
import org.bukkit.entity.Player;

public class UniversalRaytracer implements Raytracer {
  @Override
  public MovingObjectPosition raytrace(World world, Player player, RawVector3d eyeVector, RawVector3d targetVector) {
    if (eyeVector == null || targetVector == null) {
      return null;
    }
    if (includesInvalidCoordinate(eyeVector) || includesInvalidCoordinate(targetVector)) {
      return null;
    }
    Position eyePosition = eyeVector.toPosition();
    Position targetPosition = targetVector.toPosition();
    return blockHit(performRaytrace(UserRepository.userOf(player), null, eyePosition, targetPosition, 50));
  }

  /** Stops at an unloaded chunk so inspecting a block cannot load terrain. */
  public MovingObjectPosition raytraceLoaded(User user, Position eyes, Position target) {
    return blockHit(traceLoadedPath(user, eyes, target));
  }

  public boolean hasClearLoadedPath(User user, Position eyes, Position target) {
    return traceLoadedPath(user, eyes, target) == null;
  }

  private MovingObjectPosition traceLoadedPath(User user, Position eyes, Position target) {
    if (includesInvalidCoordinate(eyes) || includesInvalidCoordinate(target)) return stoppedAt(eyes);
    int hops = Math.abs(target.getBlockX() - eyes.getBlockX()) + Math.abs(target.getBlockY() - eyes.getBlockY())
      + Math.abs(target.getBlockZ() - eyes.getBlockZ());
    return performRaytrace(user, user.player().getWorld(), eyes, target, hops);
  }

  private MovingObjectPosition performRaytrace(User user, World loadedWorld, Position eyePosition, Position targetPosition, int hops) {
    BlockCache cache = user.blockCache();
    ProtocolMetadata protocol = user.meta().protocol();
    Position contextPosition = eyePosition;
    int targetX = floor(targetPosition.getX());
    int targetY = floor(targetPosition.getY());
    int targetZ = floor(targetPosition.getZ());
    int contextX = floor(contextPosition.getX());
    int contextY = floor(contextPosition.getY());
    int contextZ = floor(contextPosition.getZ());

    while (true) {
      BlockShape shape = shapeAt(cache, loadedWorld, contextX, contextY, contextZ);
      if (shape == null) return stoppedAt(contextPosition);
      if (!shape.isEmpty()) {
        BlockPosition block = new BlockPosition(contextX, contextY, contextZ);
        MovingObjectPosition hit;
        if (protocol.protocolVersion() >= ProtocolVersions.VER_1_13) {
          hit = shape.clip(eyePosition, targetPosition, block, protocol.oppositeBlockVectorBehavior());
          if (hit != null && !shape.isCubic() && protocol.protocolVersion() >= ProtocolVersions.VER_1_14) {
            applyInteractionFace(cache, shape, eyePosition, targetPosition, hit);
          }
        } else {
          BlockRaytrace legacyHit = shape.raytrace(contextPosition, targetPosition);
          hit = MovingObjectPosition.fromBlockRaytrace(legacyHit, contextPosition, targetPosition, block);
        }
        if (hit != null) return hit;
      }
      if (hops-- < 0 || (contextX == targetX && contextY == targetY && contextZ == targetZ)) {
        return MovingObjectPosition.none();
      }
      boolean arrivedAtX = true;
      boolean arrivedAtY = true;
      boolean arrivedAtZ = true;
      double lookXStep = 999.0D;
      double lookYStep = 999.0D;
      double lookZStep = 999.0D;
      if (targetX > contextX) {
        lookXStep = contextX + 1;
      } else if (targetX < contextX) {
        lookXStep = contextX;
      } else {
        arrivedAtX = false;
      }
      if (targetY > contextY) {
        lookYStep = contextY + 1;
      } else if (targetY < contextY) {
        lookYStep = contextY;
      } else {
        arrivedAtY = false;
      }
      if (targetZ > contextZ) {
        lookZStep = contextZ + 1;
      } else if (targetZ < contextZ) {
        lookZStep = contextZ;
      } else {
        arrivedAtZ = false;
      }
      double stepScaleX = 999.0D;
      double stepScaleY = 999.0D;
      double stepScaleZ = 999.0D;
      double finalDistanceX = targetPosition.getX() - contextPosition.getX();
      double finalDistanceY = targetPosition.getY() - contextPosition.getY();
      double finalDistanceZ = targetPosition.getZ() - contextPosition.getZ();
      if (arrivedAtX) {
        stepScaleX = (lookXStep - contextPosition.getX()) / finalDistanceX;
      }
      if (arrivedAtY) {
        stepScaleY = (lookYStep - contextPosition.getY()) / finalDistanceY;
      }
      if (arrivedAtZ) {
        stepScaleZ = (lookZStep - contextPosition.getZ()) / finalDistanceZ;
      }
      if (stepScaleX == -0.0D) {
        stepScaleX = -0.0001D;
      }
      if (stepScaleY == -0.0D) {
        stepScaleY = -0.0001D;
      }
      if (stepScaleZ == -0.0D) {
        stepScaleZ = -0.0001D;
      }
      Direction direction;
      if (stepScaleX < stepScaleY && stepScaleX < stepScaleZ) {
        direction = targetX > contextX ? Direction.WEST : Direction.EAST;
        contextPosition = new Position(lookXStep, contextPosition.getY() + stepScaleX * finalDistanceY, contextPosition.getZ() + stepScaleX * finalDistanceZ);
      } else if (stepScaleY < stepScaleZ) {
        direction = targetY > contextY ? Direction.DOWN : Direction.UP;
        contextPosition = new Position(contextPosition.getX() + stepScaleY * finalDistanceX, lookYStep, contextPosition.getZ() + stepScaleY * finalDistanceZ);
      } else {
        direction = targetZ > contextZ ? Direction.NORTH : Direction.SOUTH;
        contextPosition = new Position(contextPosition.getX() + stepScaleZ * finalDistanceX, contextPosition.getY() + stepScaleZ * finalDistanceY, lookZStep);
      }
      if (includesInvalidCoordinate(contextPosition)) {
        return MovingObjectPosition.none();
      }
      contextX = floor(contextPosition.getX() - (direction == Direction.EAST ? 1 : 0));
      contextY = floor(contextPosition.getY() - (direction == Direction.UP ? 1 : 0));
      contextZ = floor(contextPosition.getZ() - (direction == Direction.SOUTH ? 1 : 0));
    }
  }

  private void applyInteractionFace(BlockCache cache, BlockShape outline, Position eyes, Position target, MovingObjectPosition hit) {
    BlockPosition block = hit.getBlockPos();
    int x = block.getBlockX(), y = block.getBlockY(), z = block.getBlockZ();
    String material = cache.typeAt(x, y, z).name();
    // Vanilla's clipWithInteractionOverride keeps the outline hit point.
    MovingObjectPosition entry;
    if (material.equals("COMPOSTER") || material.equals("SCAFFOLDING")) {
      entry = BlockShapes.cubeAt(x, y, z).clip(eyes, target, block, true);
    } else if (material.equals("HOPPER")) {
      entry = hopperInteractionShape(outline, x, y, z).clip(eyes, target, block, true);
    } else if (material.equals("CAULDRON") || material.equals("WATER_CAULDRON")
      || material.equals("LAVA_CAULDRON") || material.equals("POWDER_SNOW_CAULDRON")) {
      // AbstractCauldronBlock uses only the cavity, leaving the space between the feet open.
      entry = BlockClip.clipBox(eyes, target, block, true,
        x + 0.125, y + 0.25, z + 0.125, x + 0.875, y + 1, z + 0.875);
    } else {
      return;
    }
    if (entry == null) return;
    RawVector3d origin = eyes.toNativeVec();
    if (entry.hitVec.squareDistanceTo(origin) < hit.hitVec.squareDistanceTo(origin)) {
      hit.sideHit = entry.sideHit;
    }
  }

  private BlockShape hopperInteractionShape(BlockShape outline, int x, int y, int z) {
    BlockShape bowl = BoundingBox.fromBounds(x + 0.125, y + 0.6875, z + 0.125, x + 0.875, y + 1, z + 0.875);
    // Only the side with a spout fills the gap between the spout and the rim.
    for (int i = 0; i < 4; i++) {
      Direction side = Direction.getHorizontal(i);
      double cx = x + 0.5 + side.getFrontOffsetX() * 0.375;
      double cz = z + 0.5 + side.getFrontOffsetZ() * 0.375;
      BoundingBox spout = BoundingBox.fromBounds(cx - 0.125, y + 0.25, cz - 0.125, cx + 0.125, y + 0.5, cz + 0.125);
      if (outline.intersectsWith(spout)) {
        return BlockShapes.merge(bowl, BoundingBox.fromBounds(
          cx - 0.125, y + 0.5, cz - 0.125, cx + 0.125, y + 0.625, cz + 0.125));
      }
    }
    return bowl;
  }

  public static int floor(double var0) {
	  return ClientMath.floor(var0);
  }

  // Distinguish an incomplete trace from a clear path through loaded cells.
  private MovingObjectPosition stoppedAt(Position position) {
    return new MovingObjectPosition(MovingObjectPosition.MovingObjectType.MISS, position.toNativeVec(), null, null);
  }

  private MovingObjectPosition blockHit(MovingObjectPosition hit) {
    return hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK ? hit : null;
  }

  private BlockShape shapeAt(BlockCache cache, World loadedWorld, int x, int y, int z) {
    if (loadedWorld != null) {
      if (!WorldHeight.contains(loadedWorld, y)) return BlockShapes.emptyShape();
      if (!VolatileBlockAccess.isInLoadedChunk(loadedWorld, x, z)) return null;
    }
    return cache.outlineShapeAt(x, y, z);
  }

  private boolean includesInvalidCoordinate(RawVector3d rawVector3D) {
    return Double.isNaN(rawVector3D.x()) || Double.isNaN(rawVector3D.y()) || Double.isNaN(rawVector3D.z());
  }

  private boolean includesInvalidCoordinate(Position position) {
    return Double.isNaN(position.getX()) || Double.isNaN(position.getY()) || Double.isNaN(position.getZ());
  }
}

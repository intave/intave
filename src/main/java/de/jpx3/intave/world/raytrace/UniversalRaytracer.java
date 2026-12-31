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

import de.jpx3.intave.block.shape.BlockRaytrace;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.view.BlockView;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import de.jpx3.intave.version.ProtocolVersions;

public class UniversalRaytracer implements Raytracer {
  @Override
  public MovingObjectPosition raytrace(User user, RawVector3d eyeVector, RawVector3d targetVector) {
    if (eyeVector == null || targetVector == null) {
      return null;
    }
    if (includesInvalidCoordinate(eyeVector) || includesInvalidCoordinate(targetVector)) {
      return null;
    }
    Position eyePosition = eyeVector.toPosition();
    Position targetPosition = targetVector.toPosition();
    return blockHit(performRaytrace(user, false, eyePosition, targetPosition, 50));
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
    return performRaytrace(user, true, eyes, target, hops);
  }

  private MovingObjectPosition performRaytrace(User user, boolean requireLoaded, Position eyePosition, Position targetPosition, int hops) {
    BlockView blocks = user.blocks();
    ProtocolMetadata protocol = user.meta().protocol();
    int protocolVersion = protocol.protocolVersion();
    Position contextPosition = eyePosition;
    int targetX = floor(targetPosition.getX());
    int targetY = floor(targetPosition.getY());
    int targetZ = floor(targetPosition.getZ());
    int contextX = floor(contextPosition.getX());
    int contextY = floor(contextPosition.getY());
    int contextZ = floor(contextPosition.getZ());

    while (true) {
      BlockShape shape = shapeAt(blocks, protocolVersion, requireLoaded, contextX, contextY, contextZ);
      if (shape == null) return stoppedAt(contextPosition);
      if (!shape.isEmpty()) {
        BlockPosition block = new BlockPosition(contextX, contextY, contextZ);
        MovingObjectPosition hit;
        if (protocolVersion >= ProtocolVersions.VER_1_13) {
          hit = shape.clip(eyePosition, targetPosition, block, protocol.oppositeBlockVectorBehavior());
          if (hit != null && !shape.isCubic() && protocolVersion >= ProtocolVersions.VER_1_14) {
            applyInteractionFace(user, blocks, eyePosition, targetPosition, hit);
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

  private void applyInteractionFace(User user, BlockView blocks, Position eyes, Position target, MovingObjectPosition hit) {
    BlockPosition position = hit.getBlockPos();
    BlockShape shape = blocks.interactionShapeAt(user, position);
    if (shape.isEmpty()) {
      return;
    }
    MovingObjectPosition entry = shape.clip(eyes, target, position, true);
    if (entry == null) {
      return;
    }
    // clipWithInteractionOverride changes the face but retains the original outline hit point.
    RawVector3d origin = eyes.toNativeVec();
    if (entry.hitVec.squareDistanceTo(origin) < hit.hitVec.squareDistanceTo(origin)) {
      hit.sideHit = entry.sideHit;
    }
  }

  public static int floor(double var0) {
	  return ClientMath.floor(var0);
  }

  // Distinguish an incomplete trace from a clear path through loaded cells.
  private MovingObjectPosition stoppedAt(Position position) {
    return new MovingObjectPosition(MovingObjectType.MISS, position.toNativeVec(), null, null);
  }

  private MovingObjectPosition blockHit(MovingObjectPosition hit) {
    return hit != null && hit.typeOfHit == MovingObjectType.BLOCK ? hit : null;
  }

  private BlockShape shapeAt(BlockView blocks, int protocolVersion, boolean requireLoaded, int x, int y, int z) {
    if (!blocks.heightBounds().contains(y)) {
      return BlockShapes.emptyShape();
    }
    if (requireLoaded && !blocks.isChunkLoaded(x >> 4, z >> 4)) {
      return null;
    }
    if (protocolVersion >= ProtocolVersions.VER_1_14) {
      return blocks.outlineShapeAt(x, y, z);
    }
    BlockState state = blocks.stateAt(x, y, z);
    if (!state.block().canCollideCheck(state, false)) {
      return BlockShapes.emptyShape();
    }
    return blocks.outlineShapeAt(state, x, y, z);
  }

  private boolean includesInvalidCoordinate(RawVector3d rawVector3D) {
    return Double.isNaN(rawVector3D.x()) || Double.isNaN(rawVector3D.y()) || Double.isNaN(rawVector3D.z());
  }

  private boolean includesInvalidCoordinate(Position position) {
    return Double.isNaN(position.getX()) || Double.isNaN(position.getY()) || Double.isNaN(position.getZ());
  }
}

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

package de.jpx3.intave.check.interaction.raytrace;

import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.ClientMath;
import de.jpx3.intave.share.MovingObjectPosition;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.Objects;

import static de.jpx3.intave.check.interaction.raytrace.InteractionType.EMPTY_INTERACT;
import static de.jpx3.intave.share.PlayerDigAction.ABORT_DESTROY_BLOCK;

public class RaytraceEvaluation {
  private final Interaction interactionRaytrace;
  private final BlockInteraction origin;
  private final MovingObjectPosition raycastResult;
  private final boolean airHit;
  private final Location raycastLocation;
  private final Location targetLocation;

  public RaytraceEvaluation(
    Interaction interactionRaytrace,
    BlockInteraction origin,
    MovingObjectPosition raycastResult,
    boolean airHit,
    Location raycastLocation,
    Location targetLocation
  ) {
    this.interactionRaytrace = interactionRaytrace;
    this.origin = origin;
    this.raycastResult = raycastResult;
    this.airHit = airHit;
    this.raycastLocation = raycastLocation;
    this.targetLocation = targetLocation;
  }

  public BlockInteraction origin() {
    return origin;
  }

  public MovingObjectPosition raycastResult() {
    return raycastResult;
  }

  public boolean airHit() {
    return airHit;
  }

  public Location raycastLocation() {
    return raycastLocation;
  }

  public Location targetLocation() {
    return targetLocation;
  }

  public boolean facingCheckFailed() {
    if (raycastResult != null && origin.hasFacing()) {
      RawVector3d hitVec = raycastResult.hitVec;
      float f = (float) (hitVec.x() - targetLocation.getX());
      float f1 = (float) (hitVec.y() - targetLocation.getY());
      float f2 = (float) (hitVec.z() - targetLocation.getZ());
      return Math.abs(compressAndDecompress(f) - origin.facingX()) > 0.01 ||
        Math.abs(compressAndDecompress(f1) - origin.facingY()) > 0.01 ||
        Math.abs(compressAndDecompress(f2) - origin.facingZ()) > 0.01;
    }
    return false;
  }

  private float compressAndDecompress(float f) {
    byte b = (byte) (int) (f * 16.0F);
    return (float) (b & 0xFF) / 16.0F;
  }

  public boolean hitMiss() {
    return raycastResult == null || raycastResult.hitVec == RawVector3d.ZERO;
  }

  public boolean wrongBlockFace() {
    return wrongBlockFace(origin, raycastResult);
  }

  private boolean wrongBlockFace(BlockInteraction interaction, MovingObjectPosition rayTraceResult) {
    Player player = interaction.player();
    User user = UserRepository.userOf(player);
    ProtocolMetadata protocol = user.meta().protocol();

    int sentIndex = interaction.targetDirectionIndex();
    int computedIndex = rayTraceResult == null ? sentIndex : rayTraceResult.sideHit.getIndex();

    if (protocol.oppositeBlockVectorBehavior()
      && interactionInHead(user, interaction)
      && sentIndex == rayTraceResult.sideHit.getOpposite().getIndex()) {
      return false;
    }

    // they don't send a block face here, don't make unnecessary adjustments
    if (interaction.digType() == ABORT_DESTROY_BLOCK && sentIndex == 0) {
      return false;
    }

    if (interaction.type() == EMPTY_INTERACT && sentIndex == 255) {
      return false;
    }

    return computedIndex != sentIndex;
  }

  private boolean interactionInHead(User user, BlockInteraction interaction) {
    BlockPosition blockPosition = interaction.targetBlock();
    MovementMetadata movement = user.meta().movement();
    double xDiff = blockPosition.getX() - ClientMath.floor(movement.positionX);
    double yDiff = blockPosition.getY() - ClientMath.floor(movement.positionY + movement.eyeHeight());
    double zDiff = blockPosition.getZ() - ClientMath.floor(movement.positionZ);
    return xDiff == 0 && yDiff == 0 && zDiff == 0;
  }

  public boolean positionMismatch() {
    return positionMismatch(origin, raycastLocation, targetLocation);
  }

  private boolean positionMismatch(
    BlockInteraction interaction,
    Location raycastLocation,
    Location targetLocation
  ) {
    if (interaction.type() == EMPTY_INTERACT) {
      return targetLocation.getBlockX() != -1 || targetLocation.getBlockY() != -1 || targetLocation.getBlockZ() != -1;
    }
    return raycastLocation.distance(targetLocation) > 0;
  }

  public boolean isValid() {
    return !isInvalid();
  }

  private Boolean invalidCache = null;

  public boolean isInvalid() {
    if (invalidCache != null) {
      return invalidCache;
    }
    return invalidCache = (hitMiss() || positionMismatch() || wrongBlockFace());
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) return true;
    if (o == null || getClass() != o.getClass()) return false;

    RaytraceEvaluation that = (RaytraceEvaluation) o;

    if (airHit != that.airHit) return false;
    if (!Objects.equals(origin, that.origin)) return false;
    if (!Objects.equals(raycastResult, that.raycastResult)) return false;
    if (!Objects.equals(raycastLocation, that.raycastLocation))
      return false;
    if (!Objects.equals(targetLocation, that.targetLocation))
      return false;
    return Objects.equals(invalidCache, that.invalidCache);
  }

  @Override
  public int hashCode() {
    int result = origin != null ? origin.hashCode() : 0;
    result = 31 * result + (raycastResult != null ? raycastResult.hashCode() : 0);
    result = 31 * result + (airHit ? 1 : 0);
    result = 31 * result + (raycastLocation != null ? raycastLocation.hashCode() : 0);
    result = 31 * result + (targetLocation != null ? targetLocation.hashCode() : 0);
    result = 31 * result + (invalidCache != null ? invalidCache.hashCode() : 0);
    return result;
  }
}

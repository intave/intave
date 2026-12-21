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

package de.jpx3.intave.check.movement.evaluation;

import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.block.access.VolatileBlockAccess;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.share.Position;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.List;

public final class NearbyBlockRefresh implements Runnable {
  private final Player player;
  private final List<Position> positions;

  public NearbyBlockRefresh(Player player, List<Position> positions) {
    this.player = player;
    this.positions = positions;
  }

  @Override
  public void run() {
    if (!player.isOnline()) return;
    World world = player.getWorld();
    for (Position position : positions) {
      Location location = position.toLocation(world);
      if (!Synchronizer.isOwnedByCurrentRegion(location) ||
        !VolatileBlockAccess.isInLoadedChunk(world, location.getBlockX(), location.getBlockZ())) {
        continue;
      }
      sendBlockChange(location, VolatileBlockAccess.blockAccess(location));
    }
  }

  private void sendBlockChange(Location location, Block block) {
    if (MinecraftVersions.VER1_13_0.below()) {
      player.sendBlockChange(location, block.getType(), block.getData());
      return;
    }
    try {
      Modern.SEND_BLOCK_CHANGE.invoke(player, location, Modern.GET_BLOCK_DATA.invoke(block));
    } catch (ReflectiveOperationException exception) {
      throw new IllegalStateException("Unable to refresh the block at " + location, exception);
    }
  }

  // The compile-time Bukkit interfaces predate BlockData. Resolve the 1.13+ overload once.
  private static final class Modern {
    private static final Method GET_BLOCK_DATA;
    private static final Method SEND_BLOCK_CHANGE;

    static {
      try {
        GET_BLOCK_DATA = Block.class.getMethod("getBlockData");
        SEND_BLOCK_CHANGE = Player.class.getMethod("sendBlockChange", Location.class, GET_BLOCK_DATA.getReturnType());
      } catch (NoSuchMethodException exception) {
        throw new ExceptionInInitializerError(exception);
      }
    }
  }
}

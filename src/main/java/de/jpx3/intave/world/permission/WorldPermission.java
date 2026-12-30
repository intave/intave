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

package de.jpx3.intave.world.permission;

import ac.intave.access.event.IntaveBucketActionPermissionEvent.BucketAction;
import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class WorldPermission {
  private static BlockPlacePermissionCheck blockPlacePermissionCheck;
  private static BlockBreakPermissionCheck blockBreakPermissionCheck;
  private static BucketActionPermissionCheck bucketActionPermissionCheck;

  public static void setup() {
    EventPermissionResolver resolver = new EventPermissionResolver(Modules.events());
    blockPlacePermissionCheck = resolver;
    blockBreakPermissionCheck = resolver;
    bucketActionPermissionCheck = resolver;
  }

  public static boolean blockPlacePermission(
    Player player, World world, boolean mainHand, int blockX, int blockY, int blockZ, int enumDirection, Material type, int variant
  ) {
    if (IntaveControl.DISALLOW_ALL_BLOCK_PLACEMENTS) {
//      Synchronizer.synchronize(() -> {
//        player.sendMessage(ChatColor.GRAY + "Place of " + MathHelper.formatPosition(new Location(world, blockX, blockY, blockZ)) + " type "+type+"/"+variant+" with "+(mainHand ?"main":"off")+"hand facing "+enumDirection+" is denied");
//      });
      return false;
    }
    boolean permission = blockPlacePermissionCheck.hasPermission(player, world, mainHand, blockX, blockY, blockZ, enumDirection, type, variant);
    if (IntaveControl.DEBUG_PLACE_AND_BREAK_PERMISSIONS) {
      User user = UserRepository.userOf(player);
      user.sendMessage(ChatColor.GRAY + "Place of " + MathHelper.formatPosition(new Location(world, blockX, blockY, blockZ)) + " is " + (permission ? "allowed" : "denied"));
    }
    return permission;
  }

  public static boolean blockBreakPermission(
    Player player, Block block
  ) {
    boolean permission = blockBreakPermissionCheck.hasPermission(player, block);
    if (IntaveControl.DEBUG_PLACE_AND_BREAK_PERMISSIONS) {
      User user = UserRepository.userOf(player);
      user.sendMessage(ChatColor.GRAY + "Break of " + MathHelper.formatPosition(block.getLocation()) + " is " + (permission ? "allowed" : "denied"));
    }
    return permission;
  }

  public static boolean bucketActionPermission(
    Player player, BucketAction bucketAction, Block blockClicked, BlockFace blockFace, Material bucket, ItemStack itemInHand
  ) {
    return bucketActionPermissionCheck.hasPermission(player, bucketAction, blockClicked, blockFace, bucket, itemInHand);
  }
}

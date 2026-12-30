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
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.user.User;
import org.bukkit.ChatColor;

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

  public static boolean blockPlacePermission(User user, boolean mainHand, BlockPosition position, Direction face, BlockState state) {
    if (IntaveControl.DISALLOW_ALL_BLOCK_PLACEMENTS) {
      return false;
    }
    boolean permission = blockPlacePermissionCheck.hasPermission(user, mainHand, position, face, state);
    if (IntaveControl.DEBUG_PLACE_AND_BREAK_PERMISSIONS) {
      user.sendMessage(ChatColor.GRAY + "Place of " + MathHelper.formatPosition(position) + " is " + (permission ? "allowed" : "denied"));
    }
    return permission;
  }

  public static boolean blockBreakPermission(User user, BlockPosition position) {
    boolean permission = blockBreakPermissionCheck.hasPermission(user, position);
    if (IntaveControl.DEBUG_PLACE_AND_BREAK_PERMISSIONS) {
      user.sendMessage(ChatColor.GRAY + "Break of " + MathHelper.formatPosition(position) + " is " + (permission ? "allowed" : "denied"));
    }
    return permission;
  }

  public static boolean bucketActionPermission(User user, BucketAction action, BlockPosition clicked, Material bucket) {
    return bucketActionPermissionCheck.hasPermission(user, action, clicked, bucket);
  }
}

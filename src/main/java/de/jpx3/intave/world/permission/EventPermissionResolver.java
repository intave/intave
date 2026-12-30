package de.jpx3.intave.world.permission;

import ac.intave.access.event.BlockSnapshot;
import ac.intave.access.event.IntaveBlockBreakPermissionEvent;
import ac.intave.access.event.IntaveBlockPlacePermissionEvent;
import ac.intave.access.event.IntaveBucketActionPermissionEvent;
import ac.intave.access.event.IntaveBucketActionPermissionEvent.BucketAction;
import ac.intave.access.event.IntaveInteractionPermissionEvent;
import ac.intave.access.event.ItemSnapshot;
import de.jpx3.intave.accessbackend.AccessEventDispatcher;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.inventory.ItemStack;

final class EventPermissionResolver implements BlockBreakPermissionCheck, BlockPlacePermissionCheck,
  BlockInteractionPermissionCheck, BucketActionPermissionCheck {
  private final AccessEventDispatcher events;

  EventPermissionResolver(AccessEventDispatcher events) {
    this.events = events;
  }

  @Override
  public boolean hasPermission(Player player, Block block) {
    if (!events.hasListeners(IntaveBlockBreakPermissionEvent.class)) {
      return true;
    }
    IntaveBlockBreakPermissionEvent event = new IntaveBlockBreakPermissionEvent(player.getUniqueId(), snapshot(block));
    events.fire(event);
    return !event.isCancelled();
  }

  @Override
  public boolean hasPermission(Player player, World world, boolean mainHand, int x, int y, int z,
                               int direction, Material type, int variant) {
    if (!events.hasListeners(IntaveBlockPlacePermissionEvent.class)) {
      return true;
    }
    BlockSnapshot block = new BlockSnapshot(world.getUID(), x, y, z, type.name());
    IntaveBlockPlacePermissionEvent event = new IntaveBlockPlacePermissionEvent(
      player.getUniqueId(), block, mainHand, direction, variant);
    events.fire(event);
    return !event.isCancelled();
  }

  @Override
  public boolean hasPermission(Player player, Action action, ItemStack item, Block block, BlockFace face) {
    if (!events.hasListeners(IntaveInteractionPermissionEvent.class)) {
      return true;
    }
    IntaveInteractionPermissionEvent event = new IntaveInteractionPermissionEvent(
      player.getUniqueId(), IntaveInteractionPermissionEvent.Action.valueOf(action.name()),
      snapshot(item), snapshot(block), face == null ? null : face.name());
    events.fire(event);
    return !event.isCancelled();
  }

  @Override
  public boolean hasPermission(Player player, BucketAction action, Block block, BlockFace face,
                               Material bucket, ItemStack item) {
    if (!events.hasListeners(IntaveBucketActionPermissionEvent.class)) {
      return true;
    }
    IntaveBucketActionPermissionEvent event = new IntaveBucketActionPermissionEvent(
      player.getUniqueId(), action, snapshot(block), face.name(), bucket.name(), snapshot(item));
    events.fire(event);
    return !event.isCancelled();
  }

  private BlockSnapshot snapshot(Block block) {
    if (block == null) {
      return null;
    }
    return new BlockSnapshot(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ(), block.getType().name());
  }

  private ItemSnapshot snapshot(ItemStack item) {
    return item == null ? null : new ItemSnapshot(item.getType().name(), item.getAmount(), item.getDurability());
  }
}

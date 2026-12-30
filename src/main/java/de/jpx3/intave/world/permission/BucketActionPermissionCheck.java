package de.jpx3.intave.world.permission;

import ac.intave.access.event.IntaveBucketActionPermissionEvent.BucketAction;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public interface BucketActionPermissionCheck {
  boolean hasPermission(Player player, BucketAction bucketAction, Block blockClicked, BlockFace blockFace, Material bucket, ItemStack itemInHand);
}

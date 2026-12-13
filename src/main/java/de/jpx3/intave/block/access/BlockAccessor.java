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

package de.jpx3.intave.block.access;

import de.jpx3.intave.share.BlockPosition;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Class generated using IntelliJ IDEA
 * Created by Richard Strunk 2021
 */

public interface BlockAccessor {
  Material typeOf(Block block);

  int variantIndexOf(Block block);

  /** State ID in the server's single-block update packet. Flattened registries override this. */
  default int wireStateId(Block block) {
    return (block.getType().getId() << 4) | (block.getData() & 15);
  }

  Object nativeVariantOf(Block block);

  @Deprecated
  Object nativeVariantBy(int blockId);

  float blockDamage(World world, Player player, ItemStack itemInHand, BlockPosition blockPosition);

  boolean replacementPlace(World world, Player player, BlockPosition blockPosition);
}

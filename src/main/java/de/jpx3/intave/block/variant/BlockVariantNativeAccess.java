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

package de.jpx3.intave.block.variant;

import de.jpx3.intave.block.access.BlockAccess;
import de.jpx3.intave.block.access.VolatileBlockAccess;
import de.jpx3.intave.user.User;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;

public final class BlockVariantNativeAccess {

  public static void setup() {
  }

  /**
   * This method performs a direct type lookup, which will be quite heavy if the underlying chunk has not been loaded yet.
   * To avoid this performance-bottleneck, use {@link VolatileBlockAccess#variantIndexAccess(User, World, double, double, double)} instead,
   * providing fast performance, a robust cache implementation and stable chunk fallback
   */
  @Deprecated
  public static int variantAccess(Block block) {
    return BlockAccess.global().variantIndexOf(block);
  }

  public static int variantAccess(Block block, Material source, Material target) {
    int variant = variantAccess(block);
    return source == target ? variant : BlockVariantRegister.translatedVariant(source, variant, target);
  }

  public static Object nativeVariantAccess(Block bukkitBlock) {
    return BlockAccess.global().nativeVariantOf(bukkitBlock);
  }
}

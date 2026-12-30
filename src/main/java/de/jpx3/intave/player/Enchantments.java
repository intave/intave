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

package de.jpx3.intave.player;

import org.bukkit.Bukkit;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;

public final class Enchantments {
  public static final Enchantment ENCHANTMENT_RIPTIDE;

  static {
    Enchantment riptide = null;
    if (Bukkit.getServer() != null) {
      try {
        riptide = Enchantment.getByName("RIPTIDE");
      } catch (Throwable ignored) {}
    }
    ENCHANTMENT_RIPTIDE = riptide;
  }

  public static boolean tridentRiptideEnchanted(ItemStack itemStack) {
    return itemStack.getEnchantments().containsKey(ENCHANTMENT_RIPTIDE);
  }

  public static int resolveRiptideModifier(ItemStack stack) {
    if (ENCHANTMENT_RIPTIDE == null || stack == null) {
      return 0;
    }
    return stack.getEnchantmentLevel(ENCHANTMENT_RIPTIDE);
  }
}

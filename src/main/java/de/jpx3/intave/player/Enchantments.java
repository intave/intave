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

import de.jpx3.intave.executor.BackgroundExecutors;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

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
    return resolveEnchantmentLevel(ENCHANTMENT_RIPTIDE, stack);
  }

  private static Map<String, Set<Material>> SUPPORTED_TYPES = new HashMap<>();

  private static int resolveEnchantmentLevel(Enchantment enchantment, ItemStack itemStack) {
    if (itemStack == null) {
      return 0;
    }
    Set<Material> supportedTypes = SUPPORTED_TYPES.get(enchantment.getName());
    if (supportedTypes != null && !supportedTypes.contains(itemStack.getType())) {
      return 0;
    }
    if (supportedTypes == null) {
      SUPPORTED_TYPES.put(enchantment.getName(), EnumSet.allOf(Material.class));
      BackgroundExecutors.execute(() -> {
        Set<Material> figureOutEnchantsLaterHere = EnumSet.noneOf(Material.class);
        for (Material value : Material.values()) {
          if (!value.isBlock()) {
            if (enchantment.canEnchantItem(new ItemStack(value))) {
              figureOutEnchantsLaterHere.add(value);
            }
          }
        }
        SUPPORTED_TYPES.put(enchantment.getName(), figureOutEnchantsLaterHere);
      });
    }
    return itemStack.getEnchantmentLevel(enchantment);
  }
}

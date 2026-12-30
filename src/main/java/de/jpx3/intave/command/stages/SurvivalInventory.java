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

package de.jpx3.intave.command.stages;

import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import static org.bukkit.Material.*;

final class SurvivalInventory {
  private final PlayerInventory inventory;

  SurvivalInventory(PlayerInventory inventory) {
    this.inventory = inventory;
  }

  boolean equip(boolean replace) {
    // Older Bukkit versions keep armor outside getContents().
    if (!replace && (hasItems(inventory.getContents()) || hasItems(inventory.getArmorContents()))) {
      return false;
    }

    Enchantment unbreaking = enchantment("UNBREAKING", "DURABILITY");
    Enchantment efficiency = enchantment("EFFICIENCY", "DIG_SPEED");
    Enchantment protection = enchantment("PROTECTION", "PROTECTION_ENVIRONMENTAL");

    ItemStack[] storage = new ItemStack[36];
    storage[0] = gear(DIAMOND_SWORD, 187, enchantment("SHARPNESS", "DAMAGE_ALL"), 3);
    storage[0].addEnchantment(unbreaking, 2);
    storage[1] = gear(DIAMOND_PICKAXE, 419, efficiency, 4);
    storage[1].addEnchantment(enchantment("FORTUNE", "LOOT_BONUS_BLOCKS"), 2);
    storage[1].addEnchantment(unbreaking, 3);
    storage[2] = gear(IRON_AXE, 73, efficiency, 2);
    storage[3] = gear(BOW, 48, enchantment("POWER", "ARROW_DAMAGE"), 3);
    storage[4] = new ItemStack(WATER_BUCKET);
    storage[5] = new ItemStack(COBBLESTONE, 43);
    storage[6] = new ItemStack(TORCH, 29);
    storage[7] = new ItemStack(GOLDEN_APPLE, 2);
    storage[8] = new ItemStack(COOKED_BEEF, 21);

    storage[9] = new ItemStack(ARROW, 23);
    storage[10] = new ItemStack(material("OAK_LOG", "LOG"), 13);
    storage[11] = new ItemStack(STICK, 8);
    storage[12] = new ItemStack(COAL, 17);
    storage[13] = new ItemStack(IRON_INGOT, 6);
    storage[14] = new ItemStack(material("RAW_IRON", "IRON_ORE"), 11);
    storage[15] = new ItemStack(REDSTONE, 34);
    storage[17] = new ItemStack(material("CRAFTING_TABLE", "WORKBENCH"));
    storage[18] = new ItemStack(COBBLESTONE, 64);
    storage[19] = new ItemStack(DIRT, 17);
    storage[20] = new ItemStack(GRAVEL, 8);
    storage[29] = new ItemStack(material("IRON_SHOVEL", "IRON_SPADE"), 1, (short) 96);
    storage[32] = new ItemStack(ENDER_PEARL, 4);

    ItemStack boots = gear(DIAMOND_BOOTS, 89, enchantment("FEATHER_FALLING", "PROTECTION_FALL"), 3);
    boots.addEnchantment(protection, 2);
    ItemStack leggings = gear(IRON_LEGGINGS, 64, protection, 2);
    ItemStack chestplate = gear(DIAMOND_CHESTPLATE, 58, protection, 3);
    chestplate.addEnchantment(unbreaking, 2);
    ItemStack helmet = gear(IRON_HELMET, 41, protection, 2);

    Material shield = Material.getMaterial("SHIELD");
    if (shield == null) {
      inventory.setContents(storage);
    } else {
      ItemStack offhand = new ItemStack(shield, 1, (short) 37);
      inventory.setStorageContents(storage);
      inventory.setItemInOffHand(offhand);
    }
    inventory.setArmorContents(new ItemStack[] {boots, leggings, chestplate, helmet});
    inventory.setHeldItemSlot(0);
    return true;
  }

  private boolean hasItems(ItemStack[] contents) {
    for (ItemStack item : contents) {
      if (item != null && item.getType() != AIR && item.getAmount() > 0) {
        return true;
      }
    }
    return false;
  }

  private ItemStack gear(Material material, int damage, Enchantment enchantment, int level) {
    ItemStack item = new ItemStack(material, 1, (short) damage);
    item.addEnchantment(enchantment, level);
    return item;
  }

  private Material material(String name, String legacyName) {
    Material material = Material.getMaterial(name);
    return material != null ? material : Material.valueOf(legacyName);
  }

  private Enchantment enchantment(String name, String legacyName) {
    Enchantment enchantment = Enchantment.getByName(name);
    return enchantment != null ? enchantment : Enchantment.getByName(legacyName);
  }
}

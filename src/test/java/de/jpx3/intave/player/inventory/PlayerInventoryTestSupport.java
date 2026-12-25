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

package de.jpx3.intave.player.inventory;

import de.jpx3.intave.item.ItemEnchantments;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.user.User;

import java.util.Collections;

public final class PlayerInventoryTestSupport {
  private PlayerInventoryTestSupport() {}

  public static void setHotbarItem(User user, int slot, String name) {
    setHotbarItem(user, slot, name, null);
  }

  public static void setHotbarItem(User user, int slot, String name, String enchantment) {
    setWindowItem(user, 36 + slot, name, enchantment);
  }

  public static void setOffhandItem(User user, String name) {
    setWindowItem(user, 45, name, null);
  }

  private static void setWindowItem(User user, int slot, String name, String enchantment) {
    int protocol = user.protocolVersion();
    ItemStack item = name == null ? null : new ItemStack(MinecraftKey.withDefaultNamespace(name), 1, protocol);
    if (enchantment != null) {
      item.setEnchantments(ItemEnchantments.of(Collections.singletonMap(MinecraftKey.withDefaultNamespace(enchantment), 1)));
    }
    user.meta().inventory().playerInventory().update(protocol, 0, false, Collections.singletonMap(slot, item), false, null).run();
  }
}

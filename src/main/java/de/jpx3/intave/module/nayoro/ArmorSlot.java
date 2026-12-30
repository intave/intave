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

package de.jpx3.intave.module.nayoro;

public enum ArmorSlot {
  HELMET(3, InventoryItemCategory.HELMET),
  CHESTPLATE(2, InventoryItemCategory.CHESTPLATE),
  LEGGINGS(1, InventoryItemCategory.LEGGINGS),
  BOOTS(0, InventoryItemCategory.BOOTS);

  private final int index;
  private final InventoryItemCategory category;

  ArmorSlot(int index, InventoryItemCategory category) {
    this.index = index;
    this.category = category;
  }

  public int index() {
    return index;
  }

  public InventoryItemCategory category() {
    return category;
  }

  static ArmorSlot of(String name) {
    try {
      return valueOf(name.substring(name.indexOf('_') + 1));
    } catch (IllegalArgumentException ignored) {
      return null;
    }
  }
}

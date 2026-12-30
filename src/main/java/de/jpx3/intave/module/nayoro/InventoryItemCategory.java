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

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import de.jpx3.intave.codec.StreamCodec;

import java.util.HashMap;
import java.util.Map;

import static de.jpx3.intave.codec.JsonStreamCodecs.enumCodec;

public enum InventoryItemCategory {
  SWORD(0, new double[]{6.4, 6.4, 8.0, 9.6, 11.2, 12.8}),
  PICKAXE(1, new double[]{2.4, 2.4, 3.6, 4.8, 6, 7.2, 8.4}),
  SHOVEL(2, new double[]{2.5, 2.5, 3.5, 4.5, 5.5, 10.4}),
  AXE(3, new double[]{5.6, 7.0, 7.2, 8.1, 9.0, 10.0}),
  BOW(4),

  HELMET(5),
  CHESTPLATE(6),
  LEGGINGS(7),
  BOOTS(8),

  BLOCK(9),

  OTHER(10);

  public static final StreamCodec<JsonReader, JsonWriter, InventoryItemCategory> JSON_CODEC =
    enumCodec(InventoryItemCategory.class);

  private final int id;
  private final double[] attackDamage;

  InventoryItemCategory(int id, double[] attackDamage) {
    this.id = id;
    this.attackDamage = attackDamage;
  }

  InventoryItemCategory(int id) {
    this.id = id;
    this.attackDamage = new double[]{1, 1, 1, 1, 1, 1};
  }

  public int id() {
    return id;
  }

  public double attackDamage(int slot) {
    if (slot < 0 || slot >= attackDamage.length) {
      return 0.0;
    }
    return attackDamage[slot];
  }

  static InventoryItemCategory of(String name, boolean block) {
    if (block) {
      return BLOCK;
    }
    if (name.endsWith("_HELMET") || name.endsWith("_CHESTPLATE") || name.endsWith("_LEGGINGS") || name.endsWith("_BOOTS")) {
      ArmorSlot slot = ArmorSlot.of(name);
      return slot == null ? OTHER : slot.category();
    }
    if (name.endsWith("_SWORD")) {
      return SWORD;
    }
    if (name.endsWith("_PICKAXE")) {
      return PICKAXE;
    }
    if (name.endsWith("_SHOVEL")) {
      return SHOVEL;
    }
    if (name.endsWith("_AXE")) {
      return AXE;
    }
    return OTHER;
  }

  private static final Map<Integer, InventoryItemCategory> cache = new HashMap<>();

  public static InventoryItemCategory of(int id) {
    InventoryItemCategory category = cache.get(id);
    if (category == null) {
      for (InventoryItemCategory value : values()) {
        if (value.id() == id) {
          category = value;
          break;
        }
      }
      cache.put(id, category);
    }
    return category;
  }

  public boolean isArmor() {
    return this == HELMET || this == CHESTPLATE || this == LEGGINGS || this == BOOTS;
  }

  public boolean isTool() {
    return this == PICKAXE || this == SHOVEL || this == AXE;
  }

  public boolean isSword() {
    return this == SWORD;
  }

  public boolean isBlock() {
    return this == BLOCK;
  }
}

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

package de.jpx3.intave.check.interaction.inventory;

import com.google.common.collect.ImmutableMap;
import de.jpx3.intave.version.ProtocolVersions;

import java.util.Map;

/** Vanilla menu coordinates, measured in pixels from the top left of the menu. */
final class SlotLayout {
  private static final int PITCH = 18;

  static final SlotLayout GRID = new SlotLayout(0);
  private static final SlotLayout PLAYER = new SlotLayout(46)
    .slot(0, 154, 28).grid(1, 2, 2, 98, 18).grid(5, 1, 4, 8, 8).storage(9, 84).slot(45, 77, 62);
  private static final SlotLayout LEGACY_PLAYER = new SlotLayout(45)
    .slot(0, 144, 36).grid(1, 2, 2, 88, 26).grid(5, 1, 4, 8, 8).storage(9, 84);
  private static final SlotLayout CRAFTING = new SlotLayout(46)
    .slot(0, 124, 35).grid(1, 3, 3, 30, 17).storage(10, 84);
  private static final SlotLayout HOPPER = new SlotLayout(41)
    .grid(0, 5, 1, 44, 20).storage(5, 51);
  private static final SlotLayout FURNACE = new SlotLayout(39)
    .slot(0, 56, 17).slot(1, 56, 53).slot(2, 116, 35).storage(3, 84);
  private static final SlotLayout ANVIL = new SlotLayout(39)
    .slot(0, 27, 47).slot(1, 76, 47).slot(2, 134, 47).storage(3, 84);
  private static final SlotLayout SMITHING = new SlotLayout(40)
    .grid(0, 3, 1, 8, 48).slot(3, 98, 48).storage(4, 84);
  private static final SlotLayout BREWING_STAND = new SlotLayout(41)
    .slot(0, 56, 51).slot(1, 79, 58).slot(2, 102, 51).slot(3, 79, 17).slot(4, 17, 17).storage(5, 84);
  private static final SlotLayout LEGACY_BREWING_STAND = new SlotLayout(40)
    .slot(0, 56, 46).slot(1, 79, 53).slot(2, 102, 46).slot(3, 79, 17).storage(4, 84);
  private static final SlotLayout MERCHANT = new SlotLayout(39)
    .slot(0, 136, 37).slot(1, 162, 37).slot(2, 220, 37).storage(3, 108, 84);
  private static final SlotLayout STONECUTTER = new SlotLayout(38)
    .slot(0, 20, 33).slot(1, 143, 33).storage(2, 84);
  private static final SlotLayout DISPENSER = new SlotLayout(45)
    .grid(0, 3, 3, 62, 17).storage(9, 84);
  private static final SlotLayout SHULKER_BOX = new SlotLayout(63)
    .grid(0, 9, 3, 8, 18).storage(27, 84);
  private static final Map<String, SlotLayout> MENUS = ImmutableMap.<String, SlotLayout>builder()
    .put("minecraft:generic_9x1", chest(1))
    .put("minecraft:generic_9x2", chest(2))
    .put("minecraft:generic_9x3", chest(3))
    .put("minecraft:generic_9x4", chest(4))
    .put("minecraft:generic_9x5", chest(5))
    .put("minecraft:generic_9x6", chest(6))
    .put("minecraft:shulker_box", SHULKER_BOX)
    .put("minecraft:crafting", CRAFTING)
    .put("minecraft:crafting_table", CRAFTING)
    .put("minecraft:hopper", HOPPER)
    .put("minecraft:furnace", FURNACE)
    .put("minecraft:blast_furnace", FURNACE)
    .put("minecraft:smoker", FURNACE)
    .put("minecraft:anvil", ANVIL)
    .put("minecraft:smithing", SMITHING)
    .put("minecraft:brewing_stand", BREWING_STAND)
    .put("minecraft:merchant", MERCHANT)
    .put("minecraft:stonecutter", STONECUTTER)
    .put("minecraft:dispenser", DISPENSER)
    .put("minecraft:dropper", DISPENSER)
    .put("minecraft:generic_3x3", DISPENSER)
    .build();

  private final int[] x;
  private final int[] y;

  private SlotLayout(int slots) {
    x = new int[slots];
    y = new int[slots];
  }

  static SlotLayout player(int protocol) {
    return protocol < ProtocolVersions.VER_1_9 ? LEGACY_PLAYER : PLAYER;
  }

  private static SlotLayout chest(int rows) {
    // ChestMenu leaves 13 extra pixels before the player's first storage row.
    int slots = rows * 9;
    return new SlotLayout(slots + 36).grid(0, 9, rows, 8, 18).storage(slots, 18 + rows * PITCH + 13);
  }

  static SlotLayout menu(String type, int protocol) {
    if (protocol < ProtocolVersions.VER_1_9 && type.equals("minecraft:brewing_stand")) {
      return LEGACY_BREWING_STAND;
    }
    if (protocol < ProtocolVersions.VER_1_20_1 && type.equals("minecraft:smithing")) {
      // 1.19.4 also had an experimental template menu alongside legacy smithing.
      return protocol == ProtocolVersions.VER_1_19_4 ? GRID : ANVIL;
    }
    return MENUS.getOrDefault(type, GRID);
  }

  private SlotLayout slot(int index, int left, int top) {
    x[index] = left;
    y[index] = top;
    return this;
  }

  private SlotLayout grid(int first, int columns, int rows, int left, int top) {
    for (int i = 0; i < columns * rows; i++) {
      slot(first + i, left + i % columns * PITCH, top + i / columns * PITCH);
    }
    return this;
  }

  private SlotLayout storage(int first, int top) {
    return storage(first, 8, top);
  }

  private SlotLayout storage(int first, int left, int top) {
    return grid(first, 9, 3, left, top).grid(first + 27, 9, 1, left, top + 58);
  }

  double distance(int from, int to) {
    if (from < 0 || from >= x.length || to < 0 || to >= x.length) {
      // Older named chests lack a row count. Keep the grid estimate for unknown layouts.
      return Math.hypot(from % 9 - to % 9, from / 9 - to / 9);
    }
    // Normalize before taking the length so equal diagonals match the grid fallback exactly.
    return Math.hypot((x[from] - x[to]) / (double) PITCH, (y[from] - y[to]) / (double) PITCH);
  }
}

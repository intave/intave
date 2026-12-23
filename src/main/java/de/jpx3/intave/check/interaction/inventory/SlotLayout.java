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

import de.jpx3.intave.user.meta.ProtocolMetadata;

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
  private static final SlotLayout DISPENSER = new SlotLayout(45)
    .grid(0, 3, 3, 62, 17).storage(9, 84);

  private final int[] x;
  private final int[] y;

  private SlotLayout(int slots) {
    x = new int[slots];
    y = new int[slots];
  }

  static SlotLayout player(int protocol) {
    return protocol < ProtocolMetadata.VER_1_9 ? LEGACY_PLAYER : PLAYER;
  }

  static SlotLayout menu(String type) {
    switch (type) {
      case "minecraft:crafting":
      case "minecraft:crafting_table":
        return CRAFTING;
      case "minecraft:hopper":
        return HOPPER;
      case "minecraft:dispenser":
      case "minecraft:dropper":
      case "minecraft:generic_3x3":
        return DISPENSER;
      default:
        return GRID;
    }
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
    return grid(first, 9, 3, 8, top).grid(first + 27, 9, 1, 8, top + 58);
  }

  double distance(int from, int to) {
    if (from < 0 || from >= x.length || to < 0 || to >= x.length) {
      // Preserve the existing nine-column estimate for chests and unsupported windows.
      return Math.hypot(from % 9 - to % 9, from / 9 - to / 9);
    }
    // Normalize before taking the length so equal diagonals match the grid fallback exactly.
    return Math.hypot((x[from] - x[to]) / (double) PITCH, (y[from] - y[to]) / (double) PITCH);
  }
}

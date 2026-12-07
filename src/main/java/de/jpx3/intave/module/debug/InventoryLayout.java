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

package de.jpx3.intave.module.debug;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** InventoryMenu coordinates in GUI pixels, from the top left of inventory.png. */
final class InventoryLayout {
  static final int WIDTH = 176, HEIGHT = 166;
  static final int SLOT = 0xff8b8b8b, UNKNOWN_SLOT = 0xffa38c70, SELECTION = 0xfffafafa;
  private static final int LIGHT = 0xffffffff, INSET = 0xff373737;
  private static final Grid[] GRIDS = {
    new Grid(5, 8, 8, 1, 4),       // Armor
    new Grid(1, 98, 18, 2, 2),     // Crafting inputs
    new Grid(0, 154, 28, 1, 1),    // Result
    new Grid(45, 77, 62, 1, 1),    // Offhand
    new Grid(-1, 154, 62, 1, 1),   // Debug view of the carried stack
    new Grid(9, 8, 84, 9, 3),      // Storage
    new Grid(36, 8, 142, 9, 1)     // Hotbar
  };
  static final List<Cell> CELLS = cells();

  private InventoryLayout() {}

  interface Surface {
    void rectangle(int argb, int x, int y, int width, int height, int layer);
  }

  static void drawFrame(Surface surface) {
    surface.rectangle(0xff000000, 2, 0, WIDTH - 4, HEIGHT, 0);
    surface.rectangle(0xff000000, 0, 2, WIDTH, HEIGHT - 4, 0);
    surface.rectangle(0xff555555, 2, 1, WIDTH - 4, HEIGHT - 2, 1);
    surface.rectangle(0xff555555, 1, 2, WIDTH - 2, HEIGHT - 4, 1);
    surface.rectangle(LIGHT, 2, 1, WIDTH - 6, 2, 2);
    surface.rectangle(LIGHT, 1, 2, 2, HEIGHT - 6, 2);
    surface.rectangle(0xffc6c6c6, 3, 3, WIDTH - 6, HEIGHT - 6, 2);
    // The crafting arrow is drawn in the texture between the input and result wells.
    surface.rectangle(SLOT, 134, 34, 11, 3, 3);
    for (int i = 0; i < 7; i++) surface.rectangle(SLOT, 144 + i, 29 + i, 1, 13 - 2 * i, 3);
    for (Grid grid : GRIDS) grid.drawWell(surface);
  }

  private static List<Cell> cells() {
    List<Cell> cells = new ArrayList<>();
    for (Grid grid : GRIDS) {
      for (int row = 0; row < grid.rows; row++) {
        for (int col = 0; col < grid.cols; col++) {
          cells.add(new Cell(grid.firstSlot + row * grid.cols + col, grid.x + col * 18, grid.y + row * 18));
        }
      }
    }
    return Collections.unmodifiableList(cells);
  }

  private static final class Grid {
    final int firstSlot, x, y, cols, rows;

    Grid(int firstSlot, int x, int y, int cols, int rows) {
      this.firstSlot = firstSlot;
      this.x = x;
      this.y = y;
      this.cols = cols;
      this.rows = rows;
    }

    void drawWell(Surface surface) {
      // Neighboring slots share bevel strips across the row or column.
      surface.rectangle(INSET, x - 1, y - 1, cols * 18, rows * 18, 3);
      for (int i = 0; i < cols; i++) surface.rectangle(LIGHT, x + 16 + 18 * i, y, 1, rows * 18 - 1, 4);
      for (int i = 0; i < rows; i++) surface.rectangle(LIGHT, x, y + 16 + 18 * i, cols * 18 - 1, 1, 4);
    }
  }

  static final class Cell {
    final int slot, x, y;

    Cell(int slot, int x, int y) {
      this.slot = slot;
      this.x = x;
      this.y = y;
    }
  }
}

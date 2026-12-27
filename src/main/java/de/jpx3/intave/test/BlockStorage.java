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

package de.jpx3.intave.test;

import org.bukkit.Material;
import org.bukkit.block.Block;

public final class BlockStorage {
  private final Block block;
  private Material type;

  public BlockStorage(Block block) {
    this.block = block;
  }

  public void store() {
    type = block.getType();
  }

  public void restore() {
    block.setType(type, false);
  }

  public static BlockStorage store(Block block) {
    BlockStorage storage = new BlockStorage(block);
    storage.store();
    return storage;
  }
}

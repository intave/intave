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

package de.jpx3.intave.block.fluid;

import de.jpx3.intave.block.type.Material;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FluidFlowBlockingTest {
  @Test
  void matches263FluidFlowTagForSolidBlocksSignsAndTransparentBlocks() {
    for (String name : new String[]{"STONE", "GLASS", "OAK_LEAVES", "OAK_SIGN", "OAK_WALL_SIGN", "POPLAR_HANGING_SIGN", "STRAW_BED"}) {
      assertTrue(FluidFlowBlocking.contains(Material.valueOf(name), 777), name);
    }
    for (String name : new String[]{"AIR", "WATER", "LAVA", "COBWEB", "REDSTONE_WIRE"}) {
      assertFalse(FluidFlowBlocking.contains(Material.valueOf(name), 777), name);
    }
  }
}

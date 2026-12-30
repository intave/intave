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

import de.jpx3.intave.block.Block;
import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.world.PacketTerrain;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.stream.Stream;

import static de.jpx3.intave.block.state.property.BlockStateProperties.LEVEL;
import static org.junit.jupiter.api.Assertions.*;

final class FluidTests {
  @TestFactory
  Stream<DynamicTest> levelsFollowPacketStates() {
    return PacketTerrain.forEachVersion(protocol -> {
      BlockRegistry registry = Blocks.forProtocol(protocol);
      for (Material type : List.of(Material.WATER, Material.LAVA)) {
        Block block = registry.get(type);
        for (int level = 0; level < 16; level++) {
          BlockState state = block.defaultBlockState().withProperty(LEVEL, level);
          Fluid fluid = registry.stateById(registry.stateId(state)).fluid();
          assertEquals(type == Material.WATER, fluid.isOfWater());
          assertEquals(type == Material.LAVA, fluid.isOfLava());
          assertEquals(level, fluid.level());
        }
      }
      assertTrue(registry.get(Material.STONE).defaultBlockState().fluid().isDry());
    });
  }
}

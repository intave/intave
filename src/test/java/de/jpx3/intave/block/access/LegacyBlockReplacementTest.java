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

package de.jpx3.intave.block.access;

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.Direction;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.block.state.property.BlockStateProperties.LAYERS;
import static org.junit.jupiter.api.Assertions.*;

final class LegacyBlockReplacementTest {
  @Test
  void usesThePlayersSnowLayersAfterTheServerClearsTheBlock() {
    var registry = Blocks.forProtocol(47);
    var stone = registry.get(Material.STONE);
    var grass = registry.get(Material.SHORT_GRASS);
    assertFalse(stone.canReplace(stone.defaultBlockState(), stone, Direction.UP, 1));
    assertTrue(grass.canReplace(grass.defaultBlockState(), stone, Direction.UP, 1));
    for (int layers = 1; layers <= 8; layers++) {
      var snow = registry.stateById((78 << 4) + layers - 1);
      assertEquals(layers, snow.property(LAYERS));
      assertEquals(layers == 1, snow.block().canReplace(snow, stone, Direction.UP, 1));
      assertEquals(layers < 8, snow.block().canReplace(snow, snow.block(), Direction.UP, 1));
    }
  }
}

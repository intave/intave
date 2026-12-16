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

package de.jpx3.intave.block.variant;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class TranslatedVariantTest {
  @Test
  void resolvesSharedPropertiesUsingTargetVariantIds() {
    BlockVariantRegister.overrideVariants(Map.of(
      Material.PALE_OAK_STAIRS, Map.of(42, new IndexedBlockVariant(42, Map.of("facing", "WEST", "half", "TOP"))),
      Material.BIRCH_STAIRS, Map.of(
        0, new IndexedBlockVariant(0, Map.of("facing", "NORTH", "half", "BOTTOM")),
        17, new IndexedBlockVariant(17, Map.of("facing", "WEST", "half", "TOP"))
      ),
      Material.STONE, Map.of(0, new EmptyBlockVariant())
    ));
    try {
      assertEquals(17, BlockVariantRegister.translatedVariant(Material.PALE_OAK_STAIRS, 42, Material.BIRCH_STAIRS));
      assertEquals(0, BlockVariantRegister.translatedVariant(Material.PALE_OAK_STAIRS, 42, Material.STONE));
    } finally {
      BlockVariantRegister.overrideVariants(Map.of());
    }
  }
}

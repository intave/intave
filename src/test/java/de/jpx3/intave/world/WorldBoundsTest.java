/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.world;

import com.viaversion.nbt.tag.CompoundTag;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldBoundsTest {

  @BeforeEach
  void setupVersion() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
  }

  @Test
  void boundsCodecStoresHeightRelativeToTheMinimum() {
    WorldBounds bounds = new WorldBounds(-64, 320);
    CompoundTag dimension = new CompoundTag();
    dimension.putString("effects", "minecraft:overworld");
    assertSame(dimension, WorldBounds.NBT_CODEC.encodeInto(dimension, bounds));

    assertEquals(-64, dimension.getInt("min_y"));
    assertEquals(384, dimension.getInt("height"));
    assertEquals("minecraft:overworld", dimension.getString("effects"));
    WorldBounds decoded = WorldBounds.NBT_CODEC.decode(dimension);
    assertEquals(bounds.minimum, decoded.minimum);
    assertEquals(bounds.maximumExclusive, decoded.maximumExclusive);
  }

  @Test
  void countsEverySectionIntersectingTheDimension() {
    assertEquals(24, new WorldBounds(-64, 320).sectionCount());
    assertEquals(16, new WorldBounds(0, 256).sectionCount());
    assertEquals(2, new WorldBounds(-1, 1).sectionCount());
    assertEquals(1, new WorldBounds(-32, -16).sectionCount());
    assertThrows(IllegalArgumentException.class, () -> new WorldBounds(32, 32).sectionCount());
  }

  @Test
  void containsUsesInclusiveMinimumAndExclusiveMaximum() {
    var bounds = new WorldBounds(-64, 320);
    assertTrue(bounds.contains(-64));
    assertFalse(bounds.contains(-65));
    assertTrue(bounds.contains(319));
    assertFalse(bounds.contains(320));
    assertEquals(-64, bounds.clamp(-1000));
    assertEquals(319, bounds.clamp(1000));
  }

  @Test
  void terrainBoundsAreScopedToTheConnectionAndDimension() {
    var world = World.create();
    var other = World.create();
    world.enterDimension("custom", new WorldBounds(-3000, 3001), true);
    assertTrue(world.heightBounds().contains(-3000));
    assertFalse(other.heightBounds().contains(-3000));
    long original = world.epoch();
    world.enterDimension("custom", new WorldBounds(-3000, 3001), false);
    assertEquals(original, world.epoch());
    world.enterDimension("custom", DimensionTypes.OVERWORLD, false);
    assertEquals(original + 1, world.epoch());
    assertSame(DimensionTypes.OVERWORLD, world.heightBounds());
    world.resetWorldState();
    assertSame(DimensionTypes.LEGACY, world.heightBounds());
  }
}

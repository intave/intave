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

package de.jpx3.intave.world;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import de.jpx3.intave.share.MinecraftKey;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class DimensionTypesTest {
  @Test
  void bothHeightFieldsMustBeNumericAndZeroIsAValidMinimum() {
    CompoundTag type = new CompoundTag();
    assertNull(DimensionTypes.bounds(null));
    type.putInt("height", 384);
    assertNull(DimensionTypes.bounds(type));
    type.putString("min_y", "0");
    assertNull(DimensionTypes.bounds(type));
    type.putShort("min_y", (short) 0);
    assertEquals(384, DimensionTypes.bounds(type).maximumExclusive);
    type.remove("height");
    assertNull(DimensionTypes.bounds(type));
    type.putString("height", "384");
    assertNull(DimensionTypes.bounds(type));
  }

  @Test
  void registryDecodingSkipsUnnamedEntriesAndLeavesTheFullRegistryIntact() {
    CompoundTag dimension = new CompoundTag();
    dimension.putShort("min_y", (short) -128);
    dimension.putLong("height", 384L);
    dimension.putString("effects", "minecraft:overworld");
    CompoundTag entry = new CompoundTag();
    entry.putString("name", "custom:deep");
    entry.put("element", dimension);
    CompoundTag types = new CompoundTag();
    types.put("value", new ListTag<>(List.of(new CompoundTag(), entry)));
    CompoundTag root = new CompoundTag();
    root.put("minecraft:dimension_type", types);
    CompoundTag original = root.copy();

    DimensionTypes dimensions = new DimensionTypes();
    dimensions.readRegistry(root);
    MinecraftKey key = MinecraftKey.parse("custom:deep");
    assertEquals(-128, dimensions.get(key).minimum);
    assertEquals(256, dimensions.get(key).maximumExclusive);
    assertEquals(original, root);
    dimensions.readRegistry(new CompoundTag());
    assertNull(dimensions.get(key));
  }

  @Test
  void onlyOmittedKnownPackDataUsesVanillaBoundsAndUnknownTypesKeepTheirIds() {
    DimensionTypes dimensions = new DimensionTypes();
    MinecraftKey overworld = MinecraftKey.parse("overworld");
    dimensions.add(overworld, new CompoundTag());
    dimensions.add(MinecraftKey.parse("custom:unknown"), null);
    dimensions.add(overworld, null);
    assertNull(dimensions.get(0));
    assertNull(dimensions.get(1));
    assertEquals(-64, dimensions.get(2).minimum);
    assertEquals(320, dimensions.get(2).maximumExclusive);
  }
}

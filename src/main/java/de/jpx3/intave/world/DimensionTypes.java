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
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.codec.NbtCodec;
import de.jpx3.intave.share.MinecraftKey;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static de.jpx3.intave.codec.NbtCodecs.entryListCodec;

public final class DimensionTypes {
  public static final MinecraftKey REGISTRY_KEY = MinecraftKey.withDefaultNamespace("dimension_type");
  public static final WorldBounds LEGACY = new WorldBounds(0, 256);
  public static final WorldBounds OVERWORLD = new WorldBounds(-64, 320);

  private static final NbtCodec<Map<MinecraftKey, WorldBounds>> REGISTRY_CODEC = entryListCodec(
    "name", MinecraftKey.NBT_CODEC, "element", WorldBounds.NBT_CODEC, null
  ).fieldOf("value").fieldOf(REGISTRY_KEY.fullKey());

  private Map<MinecraftKey, WorldBounds> boundsByKey = Collections.emptyMap();
  private final List<WorldBounds> boundsById = new ArrayList<>();

  public static @Nullable WorldBounds bounds(@Nullable CompoundTag type) {
    return WorldBounds.NBT_CODEC.decodeOrNull(type);
  }

  /** 1.19 through 1.20.4 send a single registry compound and reference types by key. */
  public void readRegistry(@Nullable CompoundTag registries) {
    boundsByKey = REGISTRY_CODEC.decodeOrDefault(registries, Collections.emptyMap());
  }

  /** Since 1.20.5 the entry's position across registry packets is its numeric ID. */
  public void add(MinecraftKey key, @Nullable CompoundTag type) {
    boundsById.add(type == null ? knownPackBounds(key) : bounds(type));
  }

  private static @Nullable WorldBounds knownPackBounds(MinecraftKey key) {
    switch (key.fullKey()) {
      case "minecraft:overworld":
      case "minecraft:overworld_caves":
        return OVERWORLD;
      case "minecraft:the_nether":
      case "minecraft:the_end":
        return LEGACY;
      default:
        return null;
    }
  }

  public @Nullable WorldBounds get(MinecraftKey key) {
    return boundsByKey.get(key);
  }

  public @Nullable WorldBounds get(int id) {
    return id >= 0 && id < boundsById.size() ? boundsById.get(id) : null;
  }
}

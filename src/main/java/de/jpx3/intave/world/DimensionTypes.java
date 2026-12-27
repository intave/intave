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
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.codec.NbtCodec;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.world.WorldHeight.Bounds;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static de.jpx3.intave.codec.NbtCodecs.entryListCodec;

public final class DimensionTypes {
  public static final MinecraftKey REGISTRY_KEY = MinecraftKey.withDefaultNamespace("dimension_type");
  public static final Bounds LEGACY = new Bounds(0, 256);
  private static final Bounds OVERWORLD = new Bounds(-64, 320);

  private static final NbtCodec<Map<MinecraftKey, Bounds>> REGISTRY_CODEC = entryListCodec(
    "name", MinecraftKey.NBT_CODEC, "element", Bounds.NBT_CODEC, null
  ).fieldOf("value").fieldOf(REGISTRY_KEY.fullKey());

  private Map<MinecraftKey, Bounds> boundsByKey = Collections.emptyMap();
  private final List<Bounds> boundsById = new ArrayList<>();

  public static @Nullable Bounds bounds(@Nullable CompoundTag type) {
    return Bounds.NBT_CODEC.decodeOrNull(type);
  }

  /** 1.19 through 1.20.4 send a single registry compound and reference types by key. */
  public void readRegistry(@Nullable CompoundTag registries) {
    boundsByKey = REGISTRY_CODEC.decodeOrDefault(registries, Collections.emptyMap());
  }

  /** Since 1.20.5 the entry's position across registry packets is its numeric ID. */
  public void add(MinecraftKey key, @Nullable CompoundTag type) {
    boundsById.add(type == null ? knownPackBounds(key) : bounds(type));
  }

  private static @Nullable Bounds knownPackBounds(MinecraftKey key) {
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

  public @Nullable Bounds get(MinecraftKey key) {
    return boundsByKey.get(key);
  }

  public @Nullable Bounds get(int id) {
    return id >= 0 && id < boundsById.size() ? boundsById.get(id) : null;
  }
}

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

package de.jpx3.intave.packet.wire.entity;

import com.google.common.base.CaseFormat;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.entity.size.HitboxSize;
import de.jpx3.intave.entity.type.EntityTypeData;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.share.MinecraftKey;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class SpawnEntityTypes {
  private static final Map<String, SpawnEntityTypes> TABLES = new ConcurrentHashMap<>();
  static final Type PLAYER = new Type("player", HitboxSize.playerDefault(), 105, true);
  private final Map<Integer, Type> objects = new HashMap<>();
  private final Map<MinecraftKey, Integer> objectIds = new HashMap<>();
  private final Map<Integer, Type> mobs = new HashMap<>();
  private final Map<String, EntityTypeData> livingByName = new HashMap<>(), objectsByName = new HashMap<>();

  static SpawnEntityTypes forVersion(String version) {
    return TABLES.computeIfAbsent(version, SpawnEntityTypes::new);
  }

  private SpawnEntityTypes(String version) {
    MinecraftVersion release = new MinecraftVersion(version);
    boolean separateObjectIds = !release.isAtLeast(new MinecraftVersion("1.14"));
    boolean unifiedSpawns = release.isAtLeast(new MinecraftVersion("1.19"));
    String json = Resources.resourceFromJarOrBuild("registry/entity_ids/" + version + ".json").readAsString();
    for (JsonElement element : new JsonParser().parse(json).getAsJsonArray()) {
      JsonObject row = element.getAsJsonObject();
      String name = row.get("name").getAsString();
      String group = row.get("type").getAsString();
      int id = row.get("id").getAsInt();
      int internalId = !row.has("internalId") || row.get("internalId").isJsonNull() ? id : row.get("internalId").getAsInt();
      HitboxSize size = HitboxSize.of(dimension(row, "width"), dimension(row, "height"));
      if (group.equals("object")) {
        Type type = new Type(name, size, internalId, name.replace("_", "").equalsIgnoreCase("armorstand"));
        objects.put(id, type);
        // Early registries list the armor stand only as an object, but it can also spawn as a mob.
        if (type.data.isArmorStand()) mobs.putIfAbsent(internalId, type);
      } else {
        mobs.put(id, new Type(name, size, internalId, true));
        // Before 1.14 object and mob packets use independent ID spaces.
        if (!separateObjectIds) {
          boolean living = name.equals("armor_stand") || unifiedSpawns && (row.has("metadataKeys")
            ? hasHealth(row) : !group.equals("other") && !group.equals("projectile") && !group.equals("UNKNOWN"));
          objects.put(id, new Type(name, size, internalId, living));
        }
      }
    }
    for (Type type : objects.values()) objectsByName.put(normalize(type.key.path()), type.data);
    for (Type type : mobs.values()) livingByName.put(normalize(type.key.path()), type.data);
    livingByName.putIfAbsent("player", PLAYER.data);
    objects.forEach((id, type) -> objectIds.put(type.key, id));
  }

  EntityTypeData byName(String name, boolean living) {
    String key = normalize(name);
    EntityTypeData type = (living ? livingByName : objectsByName).get(key);
    if (type == null && living) type = objectsByName.get(key);
    return type;
  }

  private static String normalize(String name) {
    return name.replace("_", "").replace(" ", "").toLowerCase(Locale.ROOT);
  }

  int objectId(MinecraftKey key) {
    Integer id = objectIds.get(key);
    if (id == null) throw new IllegalArgumentException("Unknown spawn entity type " + key);
    return id;
  }

  private static boolean hasHealth(JsonObject row) {
    for (JsonElement key : row.getAsJsonArray("metadataKeys")) {
      if ("health".equals(key.getAsString())) return true;
    }
    return false;
  }

  private static float dimension(JsonObject row, String field) {
    return !row.has(field) || row.get(field).isJsonNull() ? 0 : row.get(field).getAsFloat();
  }

  Type get(int id, boolean mob) {
    return (mob ? mobs : objects).get(id);
  }

  static final class Type {
    final MinecraftKey key;
    final EntityTypeData data;

    Type(String name, HitboxSize size, int id, boolean living) {
      String path = name;
      if (!name.equals(name.toLowerCase(Locale.ROOT))) {
        path = CaseFormat.UPPER_CAMEL.to(CaseFormat.LOWER_UNDERSCORE, name);
      }
      path = path.replace(' ', '_').replace("__", "_");
      key = MinecraftKey.withDefaultNamespace(path);
      String trackedName = CaseFormat.LOWER_UNDERSCORE.to(CaseFormat.UPPER_CAMEL, path);
      if (path.endsWith("_chest_boat") || path.endsWith("_chest_raft")) trackedName = "ChestBoat";
      else if (path.endsWith("_boat") || path.endsWith("_raft")) trackedName = "Boat";
      else if (path.equals("fireball")) trackedName = "LargeFireball";
      else if (path.equals("armorstand")) trackedName = "ArmorStand";
      data = new EntityTypeData(trackedName, size, id, living, 11);
    }
  }
}

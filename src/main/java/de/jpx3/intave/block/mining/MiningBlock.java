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

package de.jpx3.intave.block.mining;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.item.ItemComponentValue;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.share.BlockCacheEntry;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.version.ServerProtocolVersion;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

import static de.jpx3.intave.version.ProtocolVersions.*;

/** Vanilla mining defaults for each client protocol. */
final class MiningBlock {
  private static final MinecraftKey TOOL = MinecraftKey.withDefaultNamespace("tool");
  private static final boolean LEGACY_MATERIALS = org.bukkit.Material.getMaterial("OAK_PLANKS") == null;
  private static final NavigableMap<Integer, Map<String, MiningBlock>> VERSIONS = load();
  final float hardness;
  final boolean requiresTool;
  private final Map<String, Tool> tools;

  private MiningBlock(float hardness, boolean requiresTool, Map<String, Tool> tools) {
    this.hardness = hardness;
    this.requiresTool = requiresTool;
    this.tools = tools;
  }

  static String name(BlockCacheEntry entry) {
    int server = ServerProtocolVersion.current();
    if (server >= VER_1_8 && server < VER_1_13 && (entry.type().name().startsWith("LEGACY_") || LEGACY_MATERIALS)) {
      int id = entry.type().getId() << 4 | (entry.variantIndex() & 15);
      try {
        return Blocks.forProtocol(server).stateById(id).material().name().toLowerCase(Locale.ROOT);
      } catch (IllegalArgumentException unknownState) {
        return null;
      }
    }
    return entry.type().name().toLowerCase(Locale.ROOT);
  }

  static MiningBlock get(int protocol, String name) {
    if (protocol < VER_1_7_10 || protocol > VER_26_4_1) return null;
    return VERSIONS.floorEntry(protocol).getValue().get(name);
  }

  Tool tool(int protocol, String block, ItemStack held) {
    if (held == null) return Tool.HAND;
    if (protocol >= VER_1_20_5) {
      if (held.components().removed().contains(TOOL)) return Tool.HAND;
      ItemComponentValue custom = held.components().get(TOOL);
      if (custom != null) return customTool(held.protocol(), block, custom);
    }
    return tools.getOrDefault(held.type().path(), Tool.HAND);
  }

  private Tool customTool(int wireProtocol, String block, ItemComponentValue component) {
    Material material = Material.getMaterial(block.toUpperCase(Locale.ROOT));
    if (material == null || !Blocks.supportedProtocolVersions().contains(wireProtocol)) {
      return null;
    }
    BlockRegistry registry = Blocks.forProtocol(wireProtocol);
    if (registry.get(material) == null) {
      return null;
    }
    int id = registry.blockId(material);
    Float speed = null;
    Boolean correct = requiresTool ? null : Boolean.TRUE;
    for (ItemComponentValue rule : component.field("rules").elements()) {
      ItemComponentValue speedRule = rule.field("speed"), dropsRule = rule.field("correct_for_drops");
      boolean setsSpeed = speed == null && speedRule != null;
      boolean setsDrops = correct == null && dropsRule != null;
      if (!setsSpeed && !setsDrops) continue;
      ItemComponentValue blocks = rule.field("blocks");
      // Tags on a patched stack may come from the server's data pack.
      if (blocks.field("tag") != null) return null;
      for (ItemComponentValue candidate : blocks.field("ids").elements()) {
        if (candidate.number().intValue() != id) continue;
        if (setsSpeed) speed = speedRule.number().floatValue();
        if (setsDrops) correct = dropsRule.bool();
        break;
      }
    }
    return new Tool(speed == null ? component.field("default_mining_speed").number().floatValue() : speed, Boolean.TRUE.equals(correct));
  }

  static final class Tool {
    static final Tool HAND = new Tool(1.0F, false);
    final float speed;
    final boolean correct;

    Tool(float speed, boolean correct) {
      this.speed = speed;
      this.correct = correct;
    }
  }

  private static NavigableMap<Integer, Map<String, MiningBlock>> load() {
    String json = Resources.resourceFromJarOrBuild("registry/mining.json").readAsString();
    JsonObject registry = new JsonParser().parse(json).getAsJsonObject();
    List<Map<String, Tool>> profiles = new ArrayList<>();
    for (JsonElement profile : registry.getAsJsonArray("toolProfiles")) {
      Map<String, Tool> tools = new HashMap<>();
      for (Map.Entry<String, JsonElement> entry : profile.getAsJsonObject().entrySet()) {
        JsonObject tool = entry.getValue().getAsJsonObject();
        tools.put(entry.getKey(), new Tool(tool.get("speed").getAsFloat(), tool.get("correctForDrops").getAsBoolean()));
      }
      profiles.add(tools);
    }

    NavigableMap<Integer, Map<String, MiningBlock>> versions = new TreeMap<>();
    Map<String, MiningBlock> previous = Collections.emptyMap();
    for (JsonElement entry : registry.getAsJsonArray("versions")) {
      JsonObject version = entry.getAsJsonObject();
      int protocol = version.get("protocol").getAsInt();
      if (!versions.isEmpty() && protocol <= versions.lastKey()) {
        throw new IllegalStateException("Mining registry protocols must increase: " + protocol);
      }
      Map<String, MiningBlock> blocks = new HashMap<>(previous);
      for (Map.Entry<String, JsonElement> change : version.getAsJsonObject("blocks").entrySet()) {
        if (change.getValue().isJsonNull()) {
          blocks.remove(change.getKey());
        } else {
          JsonObject block = change.getValue().getAsJsonObject();
          blocks.put(change.getKey(), new MiningBlock(block.get("hardness").getAsFloat(),
            block.get("requiresTool").getAsBoolean(), profiles.get(block.get("toolProfile").getAsInt())));
        }
      }
      versions.put(protocol, blocks);
      previous = blocks;
    }
    return versions;
  }
}

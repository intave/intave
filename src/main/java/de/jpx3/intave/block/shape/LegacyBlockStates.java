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

package de.jpx3.intave.block.shape;

import de.jpx3.intave.block.BlockProperties;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.klass.Lookup;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import org.bukkit.Bukkit;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static de.jpx3.intave.version.ProtocolVersions.*;

/** Pre-flattening servers need a real World for multipart collision queries. */
final class LegacyBlockStates implements AutoCloseable {
  static final BlockPosition POSITION = new BlockPosition(8, 248, 8);
  private static final int OBSERVER_ID = 218;
  private static final int SECTION_INDEX = POSITION.getY() >> 4;
  private final Object states, blocks;
  private final int protocol;
  private final Object world, position, query, section, previous;
  private final Object[] sections;
  private final Method byId, id, blockId, blockKey, getBlock, decode, setType, properties, name, value;
  private final Method material, handBreakable, outline, collision;
  private final Field hardness, friction;
  private final Field[] coordinates = new Field[6];
  private final Field[] bounds = new Field[6];
  private final Map<Object, double[]> originalBounds = new IdentityHashMap<>();
  private final Class<?> torch;
  private final Method rayTrace;
  private final Object from, to;

  LegacyBlockStates(int protocol) throws ReflectiveOperationException {
    this.protocol = protocol;
    String prefix = "net.minecraft.server." + Lookup.version() + ".";
    Class<?> block = Class.forName(prefix + "Block");
    Class<?> state = Class.forName(prefix + "IBlockData");
    Class<?> property = Class.forName(prefix + "IBlockState");
    Class<?> pos = Class.forName(prefix + "BlockPosition");
    Class<?> access = Class.forName(prefix + "IBlockAccess");
    Class<?> level = Class.forName(prefix + "World");
    Class<?> box = Class.forName(prefix + "AxisAlignedBB");
    Class<?> entity = Class.forName(prefix + "Entity");
    Class<?> storage = Class.forName(prefix + "ChunkSection");
    boolean early = protocol < VER_1_9;
    blocks = block.getField("REGISTRY").get(null);
    blockKey = blocks.getClass().getMethod(early ? "c" : protocol >= VER_1_12 ? "getByValue" : "b", Object.class);
    states = block.getField(early ? "d" : "REGISTRY_ID").get(null);
    byId = states.getClass().getMethod(early ? "a" : "fromId", int.class);
    id = states.getClass().getMethod(early ? "b" : "getId", Object.class);
    blockId = block.getMethod("getId", block);
    getBlock = state.getMethod("getBlock");
    decode = block.getMethod("fromLegacyData", int.class);
    properties = state.getMethod(early ? "b" : protocol >= VER_1_12 ? "t" : "s");
    name = property.getMethod("a");
    value = property.getMethod("a", Comparable.class);
    material = (early ? block : state).getMethod("getMaterial");
    handBreakable = material.getReturnType().getMethod("isAlwaysDestroyable");
    hardness = block.getDeclaredField("strength");
    hardness.setAccessible(true);
    friction = block.getField("frictionFactor");
    String[] names = {"minX", "minY", "minZ", "maxX", "maxY", "maxZ"};
    for (int i = 0; i < coordinates.length; i++) {
      coordinates[i] = box.getField(String.valueOf((char) ('a' + i)));
      if (early) {
        bounds[i] = block.getDeclaredField(names[i]);
        bounds[i].setAccessible(true);
      }
    }
    if (early) {
      outline = block.getMethod("updateShape", access, pos);
      collision = block.getMethod("a", level, pos, state, box, List.class, entity);
      torch = Class.forName(prefix + "BlockTorch");
      Class<?> vec = Class.forName(prefix + "Vec3D");
      rayTrace = block.getMethod("a", level, pos, vec, vec);
      from = vec.getConstructor(double.class, double.class, double.class).newInstance(8.5, 250.0, 8.5);
      to = vec.getConstructor(double.class, double.class, double.class).newInstance(8.5, 247.0, 8.5);
    } else {
      torch = null;
      rayTrace = null;
      from = null;
      to = null;
      outline = block.getMethod(protocol >= VER_1_12 ? "b" : "a", state, access, pos);
      collision = protocol >= VER_1_12
        ? block.getMethod("a", state, level, pos, box, List.class, entity, boolean.class)
        : block.getMethod("a", state, level, pos, box, List.class, entity);
    }
    position = pos.getConstructor(int.class, int.class, int.class).newInstance(POSITION.getX(), POSITION.getY(), POSITION.getZ());
    query = box.getConstructor(double.class, double.class, double.class, double.class, double.class, double.class)
      .newInstance(6.0, 246.0, 6.0, 11.0, 251.0, 11.0);
    org.bukkit.World bukkit = Bukkit.getWorlds().get(0);
    world = bukkit.getClass().getMethod("getHandle").invoke(bukkit);
    Object chunk = Lookup.craftBukkitClass("CraftChunk").getMethod("getHandle").invoke(bukkit.getChunkAt(0, 0));
    sections = (Object[]) chunk.getClass().getMethod("getSections").invoke(chunk);
    section = storage.getConstructor(int.class, boolean.class).newInstance(SECTION_INDEX << 4, true);
    setType = storage.getMethod("setType", int.class, int.class, int.class, state);
    // Swap only for the synchronous test. No world writes, physics, lighting or chunk saves.
    previous = sections[SECTION_INDEX];
    sections[SECTION_INDEX] = section;
  }

  @Override
  public void close() throws IllegalAccessException {
    sections[SECTION_INDEX] = previous;
    for (Map.Entry<Object, double[]> entry : originalBounds.entrySet()) {
      for (int i = 0; i < bounds.length; i++) {
        bounds[i].setDouble(entry.getKey(), entry.getValue()[i]);
      }
    }
  }

  int stateId(Object state) throws ReflectiveOperationException {
    return (int) id.invoke(states, state);
  }

  Object byId(int wireId) throws ReflectiveOperationException {
    return byId.invoke(states, wireId);
  }

  Object block(Object state) throws ReflectiveOperationException {
    return getBlock.invoke(state);
  }

  Object decode(Object block, int data) throws ReflectiveOperationException {
    // The observer's metadata decoder drops the powered bit retained in the wire registry.
    if (blockId(block) == OBSERVER_ID) {
      return byId((OBSERVER_ID << 4) | data);
    }
    return decode.invoke(block, data);
  }

  int blockId(Object block) throws ReflectiveOperationException {
    return (int) blockId.invoke(null, block);
  }

  void checkProperties(LiveBlockTests test, Object block, Object state, BlockState actual)
    throws ReflectiveOperationException {
    BlockProperties physical = actual.block().properties(protocol);
    test.check("hardness", hardness.getFloat(block), physical.hardness());
    test.check("friction", friction.getFloat(block), physical.friction());
    Object type = material.invoke(protocol < VER_1_9 ? block : state);
    test.check("requires tool", !(boolean) handBreakable.invoke(type), physical.requiresCorrectTool());
    Map<String, Comparable<?>> modeled = actual.namedProperties();
    Map<?, ?> values = (Map<?, ?>) properties.invoke(state);
    String blockName = blockKey.invoke(blocks, block).toString().substring("minecraft:".length());
    for (Map.Entry<?, ?> entry : values.entrySet()) {
      String key = (String) name.invoke(entry.getKey());
      String expected = (String) value.invoke(entry.getKey(), entry.getValue());
      if (modeled.containsKey(key)) {
        String actualValue = modeled.get(key).toString();
        if (key.equals("facing") && modeled.containsKey("face") && !modeled.get("face").equals("wall")) {
          String axis = actualValue.equals("east") || actualValue.equals("west") ? "_x" : "_z";
          actualValue = modeled.get("face").equals("floor") ? "up" : "down";
          if (actual.material() == Material.LEVER) {
            actualValue += axis;
          }
        }
        test.check(key, expected, actualValue);
      } else {
        checkLegacyProperty(test, blockName, key, expected, actual, modeled);
      }
    }
  }

  private void checkLegacyProperty(LiveBlockTests test, String block, String key, String expected,
                                   BlockState state, Map<String, Comparable<?>> properties) {
    String type = state.material().name().toLowerCase(Locale.ROOT);
    switch (key) {
      case "explode":
        test.check(key, expected, String.valueOf(properties.get("unstable")));
        break;
      case "half":
        test.check(key, expected, properties.get("type"));
        break;
      case "facing":
        test.check(key, expected, block.equals("double_plant") ? "north" : "up");
        break;
      case "color":
        String color = expected.equals("silver") ? "light_gray" : expected;
        test.check(key, color + "_" + block.replace("stained_hardened_clay", "terracotta"), type);
        break;
      case "wet":
        test.check(key, Boolean.parseBoolean(expected), state.material() == Material.WET_SPONGE);
        break;
      case "damage":
        test.check(key, new String[]{"anvil", "chipped_anvil", "damaged_anvil"}[Integer.parseInt(expected)], type);
        break;
      case "axis":
        test.check(key, expected, type.endsWith("_wood") ? "none" : null);
        break;
      case "type":
      case "variant":
        checkVariant(test, block, expected, type, properties);
        break;
      case "seamless":
        if (type.startsWith("smooth_") || type.equals("sandstone_slab")
          || type.equals("quartz_slab") || type.equals("red_sandstone_slab")) {
          test.check(key, Boolean.parseBoolean(expected), !properties.containsKey("type"));
        }
        break;
      case "snowy":
      case "alt":
      case "flip":
      case "upper":
      case "suspended":
      case "contents":
      case "legacy_data":
        // These are retained only in metadata or derived from the world. The native
        // state round trip checks them, including the tile-dependent flower pot.
        break;
      default:
        test.check(key, expected, null);
    }
  }

  private void checkVariant(LiveBlockTests test, String block, String variant, String type, Map<String, Comparable<?>> properties) {
    String expected = variant;
    switch (block) {
      case "sapling":
      case "planks":
        expected += "_" + block;
        break;
      case "leaves":
      case "leaves2":
        expected += "_leaves";
        break;
      case "log":
      case "log2":
        expected += properties.containsKey("axis") ? "_log" : "_wood";
        break;
      case "cobblestone_wall":
        expected += "_wall";
        break;
      case "stone":
        expected = variant.replace("smooth_", "polished_");
        break;
      case "stonebrick":
        expected = variant.replace("stonebrick", "stone_bricks");
        break;
      case "monster_egg":
        expected = "infested_" + variant.replace("stone_brick", "brick").replace("brick", "stone_bricks");
        break;
      case "quartz_block":
        if (variant.startsWith("lines_")) {
          expected = "quartz_pillar";
          test.check("axis", variant.substring(6), properties.get("axis"));
        } else {
          expected = variant.equals("default") ? block : "chiseled_quartz_block";
        }
        break;
      case "brown_mushroom_block":
      case "red_mushroom_block":
        boolean stem = variant.endsWith("stem");
        expected = stem ? "mushroom_stem" : block;
        boolean all = variant.equals("all_outside") || variant.equals("all_stem");
        test.check("down", all, properties.get("down"));
        test.check("up", all || (!stem && !variant.equals("all_inside")), properties.get("up"));
        for (String face : new String[]{"north", "east", "south", "west"}) {
          test.check(face, all || stem || variant.contains(face), properties.get(face));
        }
        break;
      case "double_plant":
        // The upper half takes its species from the lower block.
        if ("upper".equals(properties.get("half"))) {
          return;
        }
        expected = variant.replace("syringa", "lilac").replace("double_fern", "large_fern")
          .replace("double_grass", "tall_grass").replace("double_rose", "rose_bush").replace("paeonia", "peony");
        break;
      case "tallgrass":
        expected = variant.replace("tall_grass", "short_grass");
        break;
      case "red_flower":
        expected = variant.replace("houstonia", "azure_bluet");
        break;
      case "sandstone":
      case "red_sandstone":
        expected = variant.replace("smooth_", "cut_");
        break;
      default:
        if (block.contains("slab")) {
          String base = variant.equals("default") ? "purpur" : variant.replace("wood_old", "petrified_oak");
          if (properties.containsKey("type")) {
            expected = (base.equals("stone") ? "smooth_stone" : base) + "_slab";
          } else {
            expected = "smooth_" + base;
          }
        }
    }
    test.check("variant", expected, type);
  }

  void setState(Object state) throws ReflectiveOperationException {
    setType.invoke(section, POSITION.getX() & 15, POSITION.getY() & 15, POSITION.getZ() & 15, state);
  }

  List<BoundingBox> outline(Object block, Object state) throws ReflectiveOperationException {
    // Air has placeholder unit bounds on these servers but cannot be selected.
    if (blockId(block) == 0) {
      return Collections.emptyList();
    }
    if (protocol >= VER_1_9) {
      Object result = outline.invoke(block, state, world, position);
      return result == null ? Collections.emptyList() : Collections.singletonList(read(result, coordinates, true));
    }
    outline.invoke(block, world, position);
    if (torch.isInstance(block)) {
      rayTrace.invoke(block, world, position, from, to);
    }
    return Collections.singletonList(read(block, bounds, true));
  }

  List<BoundingBox> collision(Object block, Object state) throws ReflectiveOperationException {
    List<Object> nativeBoxes = new ArrayList<>();
    if (protocol < VER_1_9) {
      // 1.8 stores the bounds on the block singleton, including the anvil's current orientation.
      if (!originalBounds.containsKey(block)) {
        double[] saved = new double[bounds.length];
        for (int i = 0; i < bounds.length; i++) {
          saved[i] = bounds[i].getDouble(block);
        }
        originalBounds.put(block, saved);
      }
      outline.invoke(block, world, position);
      collision.invoke(block, world, position, state, query, nativeBoxes, null);
    } else if (protocol >= VER_1_12) {
      collision.invoke(block, state, world, position, query, nativeBoxes, null, false);
    } else {
      collision.invoke(block, state, world, position, query, nativeBoxes, null);
    }
    List<BoundingBox> boxes = new ArrayList<>(nativeBoxes.size());
    for (Object box : nativeBoxes) {
      boxes.add(read(box, coordinates, false));
    }
    return boxes;
  }

  private BoundingBox read(Object box, Field[] fields, boolean local) throws IllegalAccessException {
    int x = local ? POSITION.getX() : 0;
    int y = local ? POSITION.getY() : 0;
    int z = local ? POSITION.getZ() : 0;
    return BoundingBox.fromLocalBounds(fields[0].getDouble(box) + x, fields[1].getDouble(box) + y,
      fields[2].getDouble(box) + z, fields[3].getDouble(box) + x, fields[4].getDouble(box) + y,
      fields[5].getDouble(box) + z);
  }
}

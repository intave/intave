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
import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.klass.Lookup;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.RawVector3d;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.block.data.BlockData;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static de.jpx3.intave.version.ProtocolVersions.*;

/** Read the running server's registries directly, including states with no corresponding item. */
final class NativeBlockStates {
  final Iterable<?> states;
  final Iterable<?> blocks;
  private final Object empty, origin;
  private final Method stateId, blockId, block, defaultState, asData;
  private final Method fluidState, fluidBlock, fluidHeight, fluidSource;
  private final Method outline, collision, interaction, inside, boxes;
  private final Object[] insideArguments;
  private final Field minX, minY, minZ, maxX, maxY, maxZ;
  private final Method hardness, material, tool, friction, speed, jump, suffocates, offset;
  private final Field hasCollision, x, y, z;
  private final Set<?> climbable, soulSpeed;

  NativeBlockStates(int protocol) throws ReflectiveOperationException {
    boolean mapped = protocol >= VER_1_20_5;
    boolean obfuscated = protocol >= VER_1_18 && !mapped;
    boolean old = protocol < VER_1_17;
    boolean spigot17 = protocol >= VER_1_17 && protocol < VER_1_18;
    String legacy = "net.minecraft.server." + Lookup.version() + ".";
    String level = old ? legacy : "net.minecraft.world.level.";
    String core = old ? legacy : "net.minecraft.core.";
    String physics = old ? legacy : "net.minecraft.world.phys.";
    Class<?> blockType = Class.forName(old ? legacy + "Block" : level + "block.Block");
    Class<?> data = Lookup.craftBukkitClass("block.data.CraftBlockData");
    Class<?> state = data.getMethod("getState").getReturnType();
    Class<?> pos = Class.forName(core + (mapped ? "BlockPos" : "BlockPosition"));
    Class<?> getter = Class.forName(level + (mapped ? "BlockGetter" : "IBlockAccess"));
    Class<?> air = Class.forName(level + (mapped ? "EmptyBlockGetter" : "BlockAccessAir"));
    empty = air.getField(old || mapped ? "INSTANCE" : "a").get(null);
    origin = pos.getConstructor(int.class, int.class, int.class).newInstance(0, 0, 0);
    Class<?> registries = Class.forName(protocol >= VER_1_19_3 ? core + "registries.BuiltInRegistries" : core + "IRegistry");
    blocks = registry(registries, blockType);
    states = registry(blockType, state);
    blockId = blocks.getClass().getMethod(mapped || spigot17 ? "getId" : "a", Object.class);
    stateId = blockType.getMethod(mapped ? "getId" : obfuscated ? "i" : "getCombinedId", state);
    block = state.getMethod(obfuscated ? "b" : "getBlock");
    boolean shiftedMethods = protocol == VER_1_19_4 || protocol == VER_1_20_3;
    if (obfuscated) {
      defaultState = blockType.getMethod(shiftedMethods ? "o" : "n");
    } else {
      defaultState = blockType.getMethod(mapped ? "defaultBlockState" : "getBlockData");
    }
    asData = data.getMethod(protocol >= VER_26_1_1 ? "createData" : "fromData", state);

    if (mapped) {
      fluidState = state.getMethod("getFluidState");
    } else if (obfuscated) {
      fluidState = state.getMethod(protocol >= VER_1_20_1 ? "u" : protocol >= VER_1_19_4 ? "r" : "o");
    } else {
      fluidState = state.getMethod(protocol < VER_1_15 ? "p" : "getFluid");
    }
    Class<?> fluid = fluidState.getReturnType();
    fluidBlock = fluid.getMethod(mapped ? "createLegacyBlock" : obfuscated ? "g" : "getBlockData");
    fluidHeight = fluid.getMethod(mapped ? "getOwnHeight" : protocol >= VER_1_16 ? "d" : "f");
    fluidSource = fluid.getMethod(obfuscated ? "b" : "isSource");

    outline = state.getMethod(obfuscated ? "j" : "getShape", getter, pos);
    collision = state.getMethod(obfuscated ? "k" : "getCollisionShape", getter, pos);
    interaction = state.getMethod(mapped ? "getInteractionShape" : protocol >= VER_1_16 ? "m" : "k", getter, pos);
    if (protocol >= VER_1_21_2) {
      Object world = Bukkit.getWorlds().get(0);
      Object handle = world.getClass().getMethod("getHandle").invoke(world);
      Class<?> levelType = Class.forName(level + "Level");
      if (protocol >= VER_1_21_5) {
        Class<?> entity = Class.forName("net.minecraft.world.entity.Entity");
        inside = state.getMethod("getEntityInsideCollisionShape", getter, pos, entity);
        // Construct an unequipped entity without adding it to the server's world.
        Object stand = Class.forName("net.minecraft.world.entity.decoration.ArmorStand")
          .getConstructor(levelType, double.class, double.class, double.class).newInstance(handle, 0.0, 0.0, 0.0);
        insideArguments = new Object[]{empty, origin, stand};
      } else {
        inside = state.getMethod("getEntityInsideCollisionShape", levelType, pos);
        insideArguments = new Object[]{handle, origin};
      }
    } else {
      inside = null;
      insideArguments = null;
    }
    String boxMethod = protocol >= VER_1_20_2 ? "e" : spigot17 ? "toList" : "d";
    boxes = outline.getReturnType().getMethod(mapped ? "toAabbs" : boxMethod);
    Class<?> box = Class.forName(physics + (mapped ? "AABB" : "AxisAlignedBB"));
    minX = box.getField(old || mapped ? "minX" : "a");
    minY = box.getField(old || mapped ? "minY" : "b");
    minZ = box.getField(old || mapped ? "minZ" : "c");
    maxX = box.getField(old || mapped ? "maxX" : "d");
    maxY = box.getField(old || mapped ? "maxY" : "e");
    maxZ = box.getField(old || mapped ? "maxZ" : "f");

    hardness = state.getMethod(mapped ? "getDestroySpeed" : protocol >= VER_1_16 ? "h" : "f", getter, pos);
    Class<?> behaviour = protocol < VER_1_16 ? blockType : blockType.getSuperclass();
    if (protocol < VER_1_16) {
      material = state.getMethod("getMaterial");
      tool = material.getReturnType().getMethod("isAlwaysDestroyable");
      friction = blockType.getMethod(protocol < VER_1_15 ? "m" : "l");
      speed = protocol < VER_1_15 ? null : blockType.getMethod("m");
      jump = protocol < VER_1_15 ? null : blockType.getMethod("n");
      hasCollision = behaviour.getDeclaredField("v");
    } else if (obfuscated) {
      boolean early20 = protocol == VER_1_20_1 || protocol == VER_1_20_2;
      material = null;
      tool = state.getMethod(protocol >= VER_1_20_1 ? "y" : protocol >= VER_1_19_4 ? "v" : "s");
      friction = blockType.getMethod(early20 ? "h" : "i");
      speed = blockType.getMethod(early20 ? "i" : "j");
      jump = blockType.getMethod(early20 ? "j" : shiftedMethods ? "l" : "k");
      hasCollision = behaviour.getDeclaredField(early20 ? "aE" : "aG");
    } else {
      material = null;
      tool = state.getMethod(mapped ? "requiresCorrectToolForDrops" : "isRequiresSpecialTool");
      friction = blockType.getMethod(mapped ? "getFriction" : "getFrictionFactor");
      speed = blockType.getMethod("getSpeedFactor");
      jump = blockType.getMethod("getJumpFactor");
      hasCollision = behaviour.getDeclaredField(mapped ? "hasCollision" : old ? "at" : "aH");
    }
    hasCollision.setAccessible(true);
    suffocates = state.getMethod(mapped ? "isSuffocating" : protocol >= VER_1_16 ? "o" : "m", getter, pos);
    offset = protocol >= VER_1_21_2 ? state.getMethod("getOffset", pos)
      : state.getMethod(mapped ? "getOffset" : protocol >= VER_1_16 ? "n" : "l", getter, pos);
    Class<?> vector = offset.getReturnType();
    x = vector.getField(old || mapped ? "x" : protocol >= VER_1_19 ? "c" : "b");
    y = vector.getField(old || mapped ? "y" : protocol >= VER_1_19 ? "d" : "c");
    z = vector.getField(old || mapped ? "z" : protocol >= VER_1_19 ? "e" : "d");
    if (protocol >= VER_1_16) {
      climbable = blockTag("climbable");
      soulSpeed = blockTag("soul_speed_blocks");
    } else {
      climbable = null;
      soulSpeed = null;
    }
  }

  private static Set<?> blockTag(String name) throws ReflectiveOperationException {
    Method getTag = Bukkit.class.getMethod("getTag", String.class, NamespacedKey.class, Class.class);
    Tag<?> tag = (Tag<?>) getTag.invoke(null, Tag.REGISTRY_BLOCKS, NamespacedKey.minecraft(name), Material.class);
    if (tag == null) {
      throw new IllegalStateException("Missing block tag " + name);
    }
    return tag.getValues();
  }

  private static Iterable<?> registry(Class<?> owner, Class<?> entry) throws ReflectiveOperationException {
    for (Field field : owner.getFields()) {
      if (Modifier.isStatic(field.getModifiers()) && Iterable.class.isAssignableFrom(field.getType())
        && field.getGenericType().getTypeName().endsWith("<" + entry.getName() + ">")) {
        return (Iterable<?>) field.get(null);
      }
    }
    throw new NoSuchFieldException("No registry of " + entry + " on " + owner);
  }

  int stateId(Object state) throws ReflectiveOperationException {
    return (int) stateId.invoke(null, state);
  }

  Object block(Object state) throws ReflectiveOperationException {
    return block.invoke(state);
  }

  int blockId(Object value) throws ReflectiveOperationException {
    return (int) blockId.invoke(blocks, value);
  }

  Object defaultState(Object value) throws ReflectiveOperationException {
    return defaultState.invoke(value);
  }

  String data(Object state) throws ReflectiveOperationException {
    return ((BlockData) asData.invoke(null, state)).getAsString();
  }

  void checkFluid(LiveBlockTests test, Object state, Fluid actual) throws ReflectiveOperationException {
    Object fluid = fluidState.invoke(state);
    String expected = data(fluidBlock.invoke(fluid));
    String modeled = "minecraft:air";
    if (!actual.isDry()) {
      // Falling metadata 8 through 15 represents the same full-height flowing fluid.
      int level = actual.falling() ? 8 : actual.level();
      modeled = "minecraft:" + (actual.isOfWater() ? "water" : "lava") + "[level=" + level + "]";
    }
    test.check("fluid", expected, modeled);
    test.check("fluid height", fluidHeight.invoke(fluid), actual.height());
    test.check("fluid source", fluidSource.invoke(fluid), actual.isSource());
  }

  void checkProperties(LiveBlockTests test, Object block, Object state, BlockProperties properties)
    throws ReflectiveOperationException {
    test.check("hardness", hardness.invoke(state, empty, origin), properties.hardness());
    test.check("friction", friction.invoke(block), properties.friction());
    test.check("hasCollision", hasCollision.getBoolean(block), properties.hasCollision());
    test.check("suffocates", suffocates.invoke(state, empty, origin), properties.suffocates());
    if (speed != null) {
      test.check("speed factor", speed.invoke(block), properties.speedFactor());
      test.check("jump factor", jump.invoke(block), properties.jumpFactor());
    }
    boolean requiresTool = material == null ? (boolean) tool.invoke(state) : !(boolean) tool.invoke(material.invoke(state));
    test.check("requires tool", requiresTool, properties.requiresCorrectTool());
    if (climbable != null) {
      Material type = ((BlockData) asData.invoke(null, state)).getMaterial();
      test.check("climbable", climbable.contains(type), properties.climbable());
      test.check("soul speed", soulSpeed.contains(type), properties.soulSpeedAffected());
    }
    Object expected = offset.getParameterCount() == 1 ? offset.invoke(state, origin) : offset.invoke(state, empty, origin);
    RawVector3d actual = properties.offsetAt(0, 0);
    test.check("offset X", x.getDouble(expected), actual.x());
    test.check("offset Y", y.getDouble(expected), actual.y());
    test.check("offset Z", z.getDouble(expected), actual.z());
  }

  List<BoundingBox> outline(Object state) throws ReflectiveOperationException {
    return boxes(outline.invoke(state, empty, origin));
  }

  List<BoundingBox> collision(Object state) throws ReflectiveOperationException {
    return boxes(collision.invoke(state, empty, origin));
  }

  List<BoundingBox> interaction(Object state) throws ReflectiveOperationException {
    return boxes(interaction.invoke(state, empty, origin));
  }

  boolean hasInsideShape() {
    return inside != null;
  }

  List<BoundingBox> inside(Object state) throws ReflectiveOperationException {
    return boxes(inside.invoke(state, insideArguments));
  }

  private List<BoundingBox> boxes(Object shape) throws ReflectiveOperationException {
    List<?> nativeBoxes = (List<?>) boxes.invoke(shape);
    List<BoundingBox> result = new ArrayList<>(nativeBoxes.size());
    for (Object box : nativeBoxes) {
      result.add(BoundingBox.fromLocalBounds(minX.getDouble(box), minY.getDouble(box), minZ.getDouble(box),
        maxX.getDouble(box), maxY.getDouble(box), maxZ.getDouble(box)));
    }
    return result;
  }
}

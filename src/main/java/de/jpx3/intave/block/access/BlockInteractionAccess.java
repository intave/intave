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

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.access.IntaveInternalException;
import de.jpx3.intave.block.variant.BlockVariantRegister;
import de.jpx3.intave.klass.Lookup;
import de.jpx3.intave.klass.rewrite.PatchyAutoTranslation;
import de.jpx3.intave.klass.rewrite.PatchyLoadingInjector;
import de.jpx3.intave.klass.rewrite.PatchyTranslateParameters;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;
import de.jpx3.intave.version.MinecraftVersions;
import net.minecraft.server.v1_8_R3.BlockSnow;
import net.minecraft.server.v1_8_R3.IBlockData;
import net.minecraft.server.v1_8_R3.WorldServer;
import org.bukkit.Material;
import org.bukkit.World;

import java.lang.reflect.Method;
import java.util.*;

public final class BlockInteractionAccess {
  private static final Set<Material> clickableMaterials = EnumSet.noneOf(Material.class);
  private static final Map<Material, Map<Integer, Material>> replaceableItems = new EnumMap<>(Material.class);

  public static void setup() {
    if (MinecraftVersions.VER1_13_0.below()) {
      PatchyLoadingInjector.loadPatchedClass("de.jpx3.intave.block.access.BlockInteractionAccess$LegacyPlacement");
    } else {
      indexReplaceableStates();
    }
    if (MinecraftVersions.VER1_14_0.atOrAbove()) {
      modernMaterialLoad();
    } else {
      legacyMaterialLoad();
    }
  }

  public static boolean isClickable(Material type) {
    return clickableMaterials.contains(type);
  }

  public static boolean replacedOnPlacement(User user, World world, BlockPosition position, Material heldItem) {
    if (MinecraftVersions.VER1_13_0.below()) {
      Object state = VolatileBlockAccess.rawVariantAccess(user, world, position);
      return LegacyPlacement.canReplace(world, position, state);
    }
    Material type = VolatileBlockAccess.typeAccess(user, world, position.x(), position.y(), position.z());
    Map<Integer, Material> variants = replaceableItems.get(type);
    if (variants == null) {
      return false;
    }
    int variant = VolatileBlockAccess.variantIndexAccess(user, world, position.x(), position.y(), position.z());
    Material item = variants.get(variant);
    return item != null && item != heldItem;
  }

  private static void indexReplaceableStates() {
    // Since 1.13 only the state and the item being placed determine this check.
    boolean flagOnState = MinecraftVersions.VER1_20.atOrAbove();
    Method getMaterial = flagOnState ? null : Lookup.serverMethod("IBlockData", "getMaterial", Lookup.serverClass("Material"));
    Method isReplaceable = Lookup.serverMethod(flagOnState ? "BlockData" : "Material", "isReplaceable", boolean.class);
    Method getBlock = Lookup.serverMethod("IBlockData", "getBlock", Lookup.serverClass("Block"));
    Method getItem = Lookup.serverMethod("Block", "getItem", Lookup.serverClass("Item"));
    try {
      Method bukkitItem = Lookup.craftBukkitClass("util.CraftMagicNumbers").getMethod("getMaterial", Lookup.serverClass("Item"));
      for (Material type : Material.values()) {
        if (!BlockVariantRegister.isIndexed(type)) {
          continue;
        }
        for (int id : BlockVariantRegister.variantIdsOf(type)) {
          Object state = BlockVariantRegister.rawVariantOf(type, id);
          if ((boolean) isReplaceable.invoke(flagOnState ? state : getMaterial.invoke(state))) {
            Object nativeItem = getItem.invoke(getBlock.invoke(state));
            Material itemType = (Material) bukkitItem.invoke(null, nativeItem);
            replaceableItems.computeIfAbsent(type, ignored -> new HashMap<>()).put(id, itemType);
          }
        }
      }
    } catch (ReflectiveOperationException exception) {
      throw new IntaveInternalException("Failed to index replaceable blocks", exception);
    }
  }

  private static void modernMaterialLoad() {
    Method isInteractable;
    try {
      isInteractable = Material.class.getMethod("isInteractable");
    } catch (NoSuchMethodException exception) {
      throw new IntaveInternalException(exception);
    }
    for (Material material : Material.values()) {
      try {
        if (material.isBlock() && (boolean) isInteractable.invoke(material)) {
          clickableMaterials.add(material);
        }
      } catch (Exception exception) {
        IntaveLogger.report("Failed to check whether " + material + " is interactable", exception);
      }
    }
  }

  private static void legacyMaterialLoad() {
    try {
      Method getBlock = Lookup.craftBukkitClass("util.CraftMagicNumbers").getMethod("getBlock", Material.class);
      for (Material material : Material.values()) {
        if (!material.isBlock()) {
          continue;
        }
        Object block = getBlock.invoke(null, material);
        if (block != null && hasInteractMethod(block.getClass())) {
          clickableMaterials.add(material);
        }
      }
    } catch (ReflectiveOperationException exception) {
      throw new IntaveInternalException("Failed to index clickable blocks", exception);
    }
  }

  private static boolean hasInteractMethod(Class<?> blockClass) {
    for (Class<?> type = blockClass; type != Object.class; type = type.getSuperclass()) {
      if (type.getSimpleName().equals("Block") || type.getSimpleName().equals("BlockBase")) {
        continue;
      }
      for (Method method : type.getDeclaredMethods()) {
        if (method.getName().equalsIgnoreCase("interact")) {
          return true;
        }
      }
    }
    return false;
  }

  static final class LegacyPlacement {
    @PatchyAutoTranslation
    static boolean canReplace(World world, BlockPosition position, Object state) {
      Object handle = ((org.bukkit.craftbukkit.v1_8_R3.CraftWorld) world).getHandle();
      if (MinecraftVersions.VER1_9_0.below()) {
        net.minecraft.server.v1_8_R3.BlockPosition pos = new net.minecraft.server.v1_8_R3.BlockPosition(position.x(), position.y(), position.z());
        return canReplace((WorldServer) handle, pos, (IBlockData) state);
      }
      net.minecraft.server.v1_9_R2.IBlockData data = (net.minecraft.server.v1_9_R2.IBlockData) state;
      return data.getBlock().a((net.minecraft.server.v1_9_R2.IBlockAccess) handle,
        new net.minecraft.server.v1_9_R2.BlockPosition(position.x(), position.y(), position.z()));
    }

    @PatchyAutoTranslation
    @PatchyTranslateParameters
    static boolean canReplace(WorldServer world, net.minecraft.server.v1_8_R3.BlockPosition position, IBlockData data) {
      // BlockSnow.a reads layers from the live world, which may no longer match the player's block.
      if (data.getBlock() instanceof BlockSnow) {
        return data.get(BlockSnow.LAYERS) == 1;
      }
      return data.getBlock().a(world, position);
    }
  }
}

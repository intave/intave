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

import de.jpx3.intave.block.access.FakeFallbackBlock;
import de.jpx3.intave.klass.rewrite.PatchyAutoTranslation;
import de.jpx3.intave.klass.rewrite.PatchyLoadingInjector;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.world.WorldHeight;
import de.jpx3.intave.world.chunk.ChunkProviderServerAccess;
import net.minecraft.server.v1_14_R1.BlockPosition;
import net.minecraft.server.v1_14_R1.IBlockAccess;
import net.minecraft.server.v1_14_R1.IBlockData;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.v1_13_R2.block.CraftBlock;
import org.bukkit.craftbukkit.v1_14_R1.CraftWorld;
import org.bukkit.craftbukkit.v1_14_R1.util.CraftMagicNumbers;

import java.util.function.ToIntFunction;

public final class BlockVariantNativeAccess {
  private static ToIntFunction<Block> flattenedStateId;

  public static void setup() {
    PatchyLoadingInjector.loadPatchedClass("de.jpx3.intave.block.variant.BlockVariantNativeAccess$NativeState");
    if (MinecraftVersions.VER1_13_0.atOrAbove()) {
      flattenedStateId = MinecraftVersions.VER1_14_0.atOrAbove() ? NativeState::worldStateId : NativeState::craftBlockStateId;
    }
  }

  public static int wireStateId(Block block) {
    if (MinecraftVersions.VER1_13_0.below()) {
      return (block.getType().getId() << 4) | (block.getData() & 15);
    }
    return flattenedStateId.applyAsInt(block);
  }

  public static Material typeOf(Block block) {
    if (MinecraftVersions.VER1_14_0.below()) {
      return block.getType();
    }
    return NativeState.material(nativeVariantAccess(block));
  }

  public static int variantAccess(Block block, Material source) {
    if (MinecraftVersions.VER1_13_0.below()) {
      return block.getData();
    }
    return Math.max(0, BlockVariantRegister.variantIndexOf(source, nativeVariantAccess(block)));
  }

  public static int variantAccess(Block block, Material source, Material target) {
    int variant = variantAccess(block, source);
    return source == target ? variant : BlockVariantRegister.translatedVariant(source, variant, target);
  }

  public static Object nativeVariantAccess(Block block) {
    if (MinecraftVersions.VER1_13_0.below()) {
      return NativeState.legacyState(block);
    }
    if (block instanceof FakeFallbackBlock || !WorldHeight.contains(block.getWorld(), block.getY())) {
      return BlockVariantRegister.rawVariantOf(Material.AIR, 0);
    }
    if (MinecraftVersions.VER1_14_0.below()) {
      return NativeState.craftBlockState(block);
    }
    Object chunk = ChunkProviderServerAccess.nativeChunkIfLoaded(block.getWorld(), block.getX() >> 4, block.getZ() >> 4);
    return chunk == null ? BlockVariantRegister.rawVariantOf(Material.AIR, 0) : NativeState.chunkState(chunk, block);
  }

  static final class NativeState {
    @PatchyAutoTranslation
    static Object legacyState(Block block) {
      return net.minecraft.server.v1_8_R3.Block.getByCombinedId(block.getType().getId() | (block.getData() & 15) << 12);
    }

    @PatchyAutoTranslation
    static Object craftBlockState(Block block) {
      return ((CraftBlock) block).getNMS();
    }

    @PatchyAutoTranslation
    static int craftBlockStateId(Block block) {
      return net.minecraft.server.v1_13_R2.Block.getCombinedId(((CraftBlock) block).getNMS());
    }

    @PatchyAutoTranslation
    static int worldStateId(Block block) {
      IBlockAccess world = ((CraftWorld) block.getWorld()).getHandle();
      return net.minecraft.server.v1_14_R1.Block.getCombinedId(world.getType(new BlockPosition(block.getX(), block.getY(), block.getZ())));
    }

    @PatchyAutoTranslation
    static Object chunkState(Object chunk, Block block) {
      return ((IBlockAccess) chunk).getType(new BlockPosition(block.getX(), block.getY(), block.getZ()));
    }

    @PatchyAutoTranslation
    static Material material(Object state) {
      return CraftMagicNumbers.getMaterial(((IBlockData) state).getBlock());
    }
  }
}

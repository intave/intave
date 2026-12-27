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

package de.jpx3.intave.world.chunk;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.klass.Lookup;
import de.jpx3.intave.klass.rewrite.PatchyAutoTranslation;
import de.jpx3.intave.klass.rewrite.PatchyLoadingInjector;
import de.jpx3.intave.version.MinecraftVersions;
import net.minecraft.server.v1_8_R3.ChunkProviderServer;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.craftbukkit.v1_9_R2.CraftWorld;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

public final class ChunkProviderServerAccess {
  private static final boolean MODERN_ACCESS = MinecraftVersions.VER1_9_0.atOrAbove();

  public static void setup() {
    String name;
    if (MODERN_ACCESS) {
      name = "de.jpx3.intave.world.chunk.ChunkProviderServerAccess$ModernAccess";
    } else {
      name = "de.jpx3.intave.world.chunk.ChunkProviderServerAccess$LegacyAccess";
    }
    PatchyLoadingInjector.loadPatchedClass(name);
  }

  public static Object chunkProviderServerOf(World world) {
    return MODERN_ACCESS ? ModernAccess.chunkProviderServerOf(world) : LegacyAccess.chunkProviderServerOf(world);
  }

  public static @Nullable Chunk legacyChunkIfLoaded(World world, int chunkX, int chunkZ) {
    return LegacyAccess.chunkIfLoaded(world, chunkX, chunkZ);
  }

  /** 1.14+ block and shape reads must also work off the server thread without loading chunks. */
  public static @Nullable Object nativeChunkIfLoaded(World world, int chunkX, int chunkZ) {
    return ModernAccess.chunkIfLoaded(world, chunkX, chunkZ);
  }

  @PatchyAutoTranslation
  static class LegacyAccess {
    @PatchyAutoTranslation
    private static Object chunkProviderServerOf(org.bukkit.World world) {
      return ((org.bukkit.craftbukkit.v1_8_R3.CraftWorld) world).getHandle().chunkProviderServer;
    }

    @PatchyAutoTranslation
    private static Chunk chunkIfLoaded(World world, int chunkX, int chunkZ) {
      ChunkProviderServer provider = (ChunkProviderServer) chunkProviderServerOf(world);
      // Spigot 1.8 registers the world before WorldServer installs its chunk provider.
      if (provider == null) {
        return null;
      }
      net.minecraft.server.v1_8_R3.Chunk chunk = provider.getChunkIfLoaded(chunkX, chunkZ);
      return chunk == null ? null : chunk.bukkitChunk;
    }
  }

  @PatchyAutoTranslation
  static class ModernAccess {
    private static final Method LIGHT_CHUNK_LOOKUP = MinecraftVersions.VER1_20.atOrAbove()
      ? Lookup.serverMethod("ChunkProviderServer", "c", new Class<?>[]{int.class, int.class}, Lookup.serverClass("LightChunk"))
      : null;

    @PatchyAutoTranslation
    private static Object chunkProviderServerOf(org.bukkit.World world) {
      return ((CraftWorld) world).getHandle().getChunkProvider();
    }

    @PatchyAutoTranslation
    static Object chunkIfLoaded(World world, int chunkX, int chunkZ) {
      net.minecraft.server.v1_14_R1.ChunkProviderServer provider =
        ((org.bukkit.craftbukkit.v1_14_R1.CraftWorld) world).getHandle().getChunkProvider();
      if (LIGHT_CHUNK_LOOKUP == null) {
        return provider.c(chunkX, chunkZ);
      }
      try {
        return LIGHT_CHUNK_LOOKUP.invoke(provider, chunkX, chunkZ);
      } catch (IllegalAccessException | InvocationTargetException ignored) {
        return null;
      }
    }
  }
}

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

import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.klass.rewrite.PatchyAutoTranslation;
import de.jpx3.intave.klass.rewrite.PatchyLoadingInjector;
import net.minecraft.server.v1_8_R3.ChunkProviderServer;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.craftbukkit.v1_9_R2.CraftWorld;

public final class ChunkProviderServerAccess {
  private static final boolean MODERN_ACCESS = MinecraftVersions.VER1_9_0.atOrAbove();

  public static void setup() {
    String name;
    if (MODERN_ACCESS) {
      name = "de.jpx3.intave.world.chunk.ChunkProviderServerAccess$ModernAccess";
    } else {
      name = "de.jpx3.intave.world.chunk.ChunkProviderServerAccess$LegacyAccess";
    }
    ClassLoader classLoader = ChunkProviderServerAccess.class.getClassLoader();
    PatchyLoadingInjector.loadUnloadedClassPatched(classLoader, name);
  }

  public static Object chunkProviderServerOf(World world) {
    return MODERN_ACCESS ? ModernAccess.chunkProviderServerOf(world) : LegacyAccess.chunkProviderServerOf(world);
  }

  public static @Nullable Chunk legacyChunkIfLoaded(World world, int chunkX, int chunkZ) {
    return LegacyAccess.chunkIfLoaded(world, chunkX, chunkZ);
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
    @PatchyAutoTranslation
    private static Object chunkProviderServerOf(org.bukkit.World world) {
      return ((CraftWorld) world).getHandle().getChunkProvider();
    }
  }
}

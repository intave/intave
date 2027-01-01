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
import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.fluid.Fluids;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.variant.BlockVariant;
import de.jpx3.intave.block.variant.BlockVariantRegister;
import de.jpx3.intave.gc.GarbageCollector;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.User;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.world.WorldHeight;
import de.jpx3.intave.world.chunk.ChunkProviderServerAccess;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.metadata.MetadataValue;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class VolatileBlockAccess {
  private static boolean legacyChunkAccess;

  public static void setup() {
    legacyChunkAccess = MinecraftVersions.VER1_9_0.below();
  }

  public static Block fakeBlockAccess(User user, Location location) {
    int blockX = location.getBlockX();
    int blockY = location.getBlockY();
    int blockZ = location.getBlockZ();
    return new FakeFallbackBlock(location.getWorld()) {
      @Override
      public Material getType() {
        return typeAccess(user, blockX, blockY, blockZ);
//        return BlockTypeAccess.typeAccess(this);
      }

      @Override
      @Deprecated
      public int getTypeId() {
        return getType().getId();
      }

      @Override
      public int getX() {
        return blockX;
      }

      @Override
      public int getY() {
        return blockY;
      }

      @Override
      public int getZ() {
        return blockZ;
      }

      @Override
      public Block getRelative(int x, int y, int z) {
        return fakeBlockAccess(user, getLocation().clone().add(x, y, z));
      }

      @Override
      public Block getRelative(BlockFace blockFace) {
        return getRelative(blockFace, 1);
      }

      @Override
      public Block getRelative(BlockFace blockFace, int length) {
        return fakeBlockAccess(user, getLocation().clone().add(blockFace.getModX() * length, blockFace.getModY() * length, blockFace.getModZ() * length));
      }

      @Override
      public boolean hasMetadata(String key) {
        return blockAccess(getLocation()).hasMetadata(key);
      }

      @Override
      public List<MetadataValue> getMetadata(String key) {
        return blockAccess(getLocation()).getMetadata(key);
      }
    };
  }

  public static Block blockAccess(Location location) {
    return blockAccess(location.getWorld(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
  }

  public static Block blockAccess(World blockAccess, BlockPosition position) {
    return blockAccess(blockAccess, position.x(), position.y(), position.z());
  }

  public static Block blockAccess(World blockAccess, double x, double y, double z) {
    return blockAccess(blockAccess, floor(x), floor(y), floor(z));
  }

  public static Block blockAccess(World blockAccess, int x, int y, int z) {
    if (legacyChunkAccess) {
      // On 1.8 even an already loaded chunk is removed from the unload queue by World.getBlockAt.
      Chunk chunk = ChunkProviderServerAccess.legacyChunkIfLoaded(blockAccess, x >> 4, z >> 4);
      return chunk == null
        ? EMERGENCY_FALLBACK_BLOCKS.computeIfAbsent(blockAccess, FakeFallbackBlock::new)
        : chunk.getBlock(x & 15, y, z & 15);
    }
    if (isInLoadedChunk(blockAccess, x, z) || Bukkit.isPrimaryThread()) {
      try {
        return blockAccess.getBlockAt(x, y, z);
      } catch (IllegalStateException exception) {
        // problems with async chunk loading
        IntaveLogger.report("Failed to access a block during asynchronous chunk loading", exception);
        return fallbackBlock(blockAccess);
      }
    }
    return fallbackBlock(blockAccess);
  }

  private static final Map<World, Block> EMERGENCY_FALLBACK_BLOCKS = GarbageCollector.watch(new ConcurrentHashMap<>());

  private static Block fallbackBlock(World world) {
    Location spawnLocation = world.getSpawnLocation();
    if (!isInLoadedChunk(world, spawnLocation.getBlockX(), spawnLocation.getBlockZ())) {
      return EMERGENCY_FALLBACK_BLOCKS.computeIfAbsent(world, FakeFallbackBlock::new);
    }
    return world.getBlockAt(spawnLocation.getBlockX(), WorldHeight.minimum(world) - 1, spawnLocation.getBlockZ());
  }


  public static Fluid fluidAccess(User user, Location location) {
    return fluidAccess(user, location.getWorld(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
  }

  public static Fluid fluidAccess(User user, BlockPosition position) {
    return fluidAccess(user, user.player().getWorld(), position.getBlockX(), position.getBlockY(), position.getBlockZ());
  }

  public static Fluid fluidAccess(User user, MutableBlockPosition position) {
    return fluidAccess(user, user.player().getWorld(), position.x(), position.y(), position.z());
  }

  public static Fluid fluidAccess(User user, World blockAccess, double x, double y, double z) {
    return fluidAccess(user, blockAccess, floor(x), floor(y), floor(z));
  }

  public static Fluid fluidAccess(User user, double x, double y, double z) {
    return fluidAccess(user, user.player().getWorld(), floor(x), floor(y), floor(z));
  }

  public static Fluid fluidAccess(User user, Position lastPosition) {
    return fluidAccess(user, user.player().getWorld(), lastPosition.getBlockX(), lastPosition.getBlockY(), lastPosition.getBlockZ());
  }

  public static Fluid fluidAccess(User user, int blockX, int blockY, int blockZ) {
    return fluidAccess(user, user.player().getWorld(), blockX, blockY, blockZ);
  }

  public static Fluid fluidAccess(User user, World world, int blockX, int blockY, int blockZ) {
    Material type = typeAccess(user, world, blockX, blockY, blockZ);
    int variantIndex = variantIndexAccess(user, world, blockX, blockY, blockZ);
    return Fluids.fluidStateOf(type, variantIndex);
  }

  public static Material typeAccess(User user, Location location) {
    return typeAccess(user, location.getWorld(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
  }

  public static Material typeAccess(User user, BlockPosition position) {
    return typeAccess(user, user.player().getWorld(), position.getBlockX(), position.getBlockY(), position.getBlockZ());
  }

  public static Material typeAccess(User user, MutableBlockPosition position) {
    return typeAccess(user, user.player().getWorld(), position.x(), position.y(), position.z());
  }

  public static Material typeAccess(User user, Position position) {
    return typeAccess(user, user.player().getWorld(), position.getBlockX(), position.getBlockY(), position.getBlockZ());
  }

  public static Material typeAccess(User user, World world, Position position) {
    return typeAccess(user, world, position.getBlockX(), position.getBlockY(), position.getBlockZ());
  }

  public static Material typeAccess(User user, int blockX, int blockY, int blockZ) {
    World world = user.player().getWorld();
    return typeAccess(user, world, blockX, blockY, blockZ);
  }

  public static Material typeAccess(User user, double x, double y, double z) {
    return typeAccess(user, user.player().getWorld(), floor(x), floor(y), floor(z));
  }

  public static Material typeAccess(User user, World blockAccess, double x, double y, double z) {
    return typeAccess(user, blockAccess, floor(x), floor(y), floor(z));
  }

  public static @NotNull Material typeAccess(User user, World blockAccess, int blockX, int blockY, int blockZ) {
    BlockCacheEntry blockCacheEntry = user.blockCache().peekStateAt(blockX, blockY, blockZ);
    if (blockCacheEntry != null) {
      return blockCacheEntry.type();
    }
    if (isInLoadedChunk(blockAccess, blockX, blockZ) || Bukkit.isPrimaryThread()) {
      return user.blockCache().typeAt(blockX, blockY, blockZ);
    }
    return Material.AIR;
  }

  public static BlockVariant variantAccess(User user, Location location) {
    return variantAccess(user, location.getWorld(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
  }

  public static BlockVariant variantAccess(User user, BlockPosition position) {
    return variantAccess(user, user.player().getWorld(), position.getBlockX(), position.getBlockY(), position.getBlockZ());
  }

  public static BlockVariant variantAccess(User user, double x, double y, double z) {
    return variantAccess(user, user.player().getWorld(), x, y, z);
  }

  public static BlockVariant variantAccess(User user, World blockAccess, double x, double y, double z) {
    return variantAccess(user, blockAccess, floor(x), floor(y), floor(z));
  }

  public static BlockVariant variantAccess(User user, Position lastPosition) {
    return variantAccess(user, user.player().getWorld(), lastPosition.getBlockX(), lastPosition.getBlockY(), lastPosition.getBlockZ());
  }

  public static BlockVariant variantAccess(User user, World blockAccess, int blockX, int blockY, int blockZ) {
    Material type = typeAccess(user, blockAccess, blockX, blockY, blockZ);
    int variantIndex = variantIndexAccess(user, blockAccess, blockX, blockY, blockZ);
    return BlockVariantRegister.variantOf(type, variantIndex);
  }

  static Object rawVariantAccess(User user, World world, BlockPosition position) {
    int x = position.getX();
    int y = position.getY();
    int z = position.getZ();
    Material type = typeAccess(user, world, x, y, z);
    int variant = variantIndexAccess(user, world, x, y, z);
    return BlockVariantRegister.rawVariantOf(type, variant);
  }

  public static int variantIndexAccess(User user, Position position) {
    return variantIndexAccess(user, user.player().getWorld(), position.getBlockX(), position.getBlockY(), position.getBlockZ());
  }

  public static int variantIndexAccess(User user, Location location) {
    return variantIndexAccess(user, location.getWorld(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
  }

  public static int variantIndexAccess(User user, BlockPosition position) {
    return variantIndexAccess(user, user.player().getWorld(), position.getBlockX(), position.getBlockY(), position.getBlockZ());
  }

  public static int variantIndexAccess(User user, World blockAccess, double x, double y, double z) {
    return variantIndexAccess(user, blockAccess, floor(x), floor(y), floor(z));
  }

  public static int variantIndexAccess(User user, World blockAccess, int blockX, int blockY, int blockZ) {
    BlockCacheEntry blockCacheEntry = user.blockCache().peekStateAt(blockX, blockY, blockZ);
    if (blockCacheEntry != null) {
      return blockCacheEntry.variantIndex();
    }
    if (isInLoadedChunk(blockAccess, blockX, blockZ) || Bukkit.isPrimaryThread()) {
      return user.blockCache().variantIndexAt(blockX, blockY, blockZ);
    }
    return 0;
  }

  public static BlockShape collisionShapeAccess(User user, BlockPosition position) {
    return collisionShapeAccess(user, position.getX(), position.getY(), position.getZ());
  }

  public static BlockShape collisionShapeAccess(User user, MutableBlockPosition position) {
    return collisionShapeAccess(user, position.x(), position.y(), position.z());
  }

  public static BlockShape collisionShapeAccess(User user, int x, int y, int z) {
    BlockCacheEntry blockCacheEntry = user.blockCache().peekStateAt(x, y, z);
    if (blockCacheEntry != null) {
      return blockCacheEntry.collisionShape();
    }
    if (isInLoadedChunk(user.player().getWorld(), x, z) || Bukkit.isPrimaryThread()) {
      return user.blockCache().collisionShapeAt(x, y, z);
    }
    return BlockShapes.emptyShape();
  }

  public static BlockShape collisionShapeAccess(User user, Position position) {
    return collisionShapeAccess(user, position.getBlockX(), position.getBlockY(), position.getBlockZ());
  }

  private static int floor(double value) {
	  return ClientMath.floor(value);
  }

  public static boolean isInLoadedChunk(World world, int x, int z) {
    int chunkX = x >> 4;
    int chunkZ = z >> 4;
    return world.isChunkLoaded(chunkX, chunkZ);
  }
}

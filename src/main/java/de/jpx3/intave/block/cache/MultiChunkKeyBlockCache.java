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

package de.jpx3.intave.block.cache;

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.block.access.VolatileBlockAccess;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.ShapeResolverPipeline;
import de.jpx3.intave.block.cache.store.BlockStore;
import de.jpx3.intave.block.cache.store.CopyOnWriteArrayLocalBlockStore;
import de.jpx3.intave.block.type.BlockTypeAccess;
import de.jpx3.intave.block.variant.BlockVariantNativeAccess;
import de.jpx3.intave.diagnostic.ShapeAccessFlowStudy;
import de.jpx3.intave.math.Hypot;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.share.BlockCacheEntry;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.world.WorldHeight;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.HashSet;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import static de.jpx3.intave.IntaveControl.DISABLE_BLOCK_CACHING_ENTIRELY;

final class MultiChunkKeyBlockCache implements BlockCache {
  private static final int CACHE_RESET_DISTANCE_CHUNKS = 2;
  private static final int CACHE_RESET_SIZE = 4096;
  private static final long PURGE_INTERVAL_MILLIS = 500L;

  private final Player player;
  private final ShapeResolverPipeline shapeResolver;
  private final BlockStore blockCache;
  private final Map<BlockPosition, BlockCacheEntry> speculativeHeads = new ConcurrentHashMap<>(8);
  private final Map<BlockPosition, Integer> speculativeSequenceNumbers = new ConcurrentHashMap<>(8);
  private final HashSet<Long> speculationKeys = new HashSet<>(8);

  private final BlockStateReplacementCache replacementCache;
  private final AtomicReference<Region> watched = new AtomicReference<>();
  private int originChunkX, originChunkY, originChunkZ;
  private int chunkX, chunkY, chunkZ;

  public MultiChunkKeyBlockCache(
    Player player, ShapeResolverPipeline resolver
  ) {
    this(player, resolver, CopyOnWriteArrayLocalBlockStore.of());
  }

  MultiChunkKeyBlockCache(
    Player player, ShapeResolverPipeline resolver, BlockStore blockCache
  ) {
    this.player = player;
    this.shapeResolver = resolver;
    this.blockCache = blockCache;
    this.replacementCache = new BlockStateReplacementCache(MultiChunkKeyBlockCache::bigKey);
  }

  @Override
  public boolean trackRegion(Region previous, Region next) {
    if (watched.getAndSet(next) != previous || previous == null) {
      return false;
    }
    // Let stateAt perform its usual cleanup when the scan crosses a section boundary.
    return next.insideSection(chunkX, chunkY, chunkZ)
      || (blockCache.size() <= CACHE_RESET_SIZE && System.currentTimeMillis() - lastPurge <= PURGE_INTERVAL_MILLIS);
  }

  private void invalidateRegionAt(int x, int y, int z) {
    Region region = watched.get();
    if (region != null && region.contains(x, y, z)) {
      watched.set(null);
    }
  }

  @Override
  public WorldHeight.Bounds heightBounds() {
    return WorldHeight.bounds(player.getWorld());
  }

  @Override
  public BlockCacheEntry peekStateAt(int posX, int posY, int posZ) {
    if (!heightBounds().contains(posY)) {
      return BlockCacheEntry.empty();
    }
    BlockCacheEntry replacement = replacementCache.byKey(bigKey(posX, posY, posZ));
    return replacement == null ? blockCache.get(posX, posY, posZ) : replacement;
  }

  @Override
  public @NotNull BlockCacheEntry stateAt(int posX, int posY, int posZ) {
    World world = player.getWorld();
    WorldHeight.Bounds bounds = WorldHeight.bounds(world);
    if (!bounds.contains(posY)) {
      return BlockCacheEntry.empty();
    }
    int chunkX = posX >> 4, chunkY = posY >> 4, chunkZ = posZ >> 4;
    ShapeAccessFlowStudy.requests++;
    int cachedBlocks = blockCache.size();
    if (cachedBlocks == 0) {
      this.originChunkX = chunkX;
      this.originChunkY = chunkY;
      this.originChunkZ = chunkZ;
    }
    if (chunkX != this.chunkX || chunkY != this.chunkY || chunkZ != this.chunkZ) {
      this.chunkX = chunkX;
      this.chunkY = chunkY;
      this.chunkZ = chunkZ;
      double horizontalDistance = Hypot.fast(chunkX - originChunkX, chunkZ - originChunkZ);
      int verticalDistance = Math.abs(chunkY - originChunkY);
      if (horizontalDistance > CACHE_RESET_DISTANCE_CHUNKS
        || verticalDistance > CACHE_RESET_DISTANCE_CHUNKS
        || cachedBlocks > CACHE_RESET_SIZE) {
        this.originChunkX = chunkX;
        this.originChunkY = chunkY;
        this.originChunkZ = chunkZ;
        invalidateCache();
      }
      purgeOverrides();
    }
    long key = bigKey(posX, posY, posZ);
    BlockCacheEntry blockCacheEntry = replacementCache.byKey(key);
    if (blockCacheEntry != null) {
      return blockCacheEntry;
    }
    blockCacheEntry = blockCache.get(posX, posY, posZ);
    if (blockCacheEntry == null) {
      Block block = VolatileBlockAccess.blockAccess(world, posX, posY, posZ);
      if (!bounds.contains(block.getY())) {
        watched.set(null);
        return BlockCacheEntry.empty();
      }
      blockCacheEntry = resolveStateAt(world, block, posX, posY, posZ);
      if (DISABLE_BLOCK_CACHING_ENTIRELY || !blockCache.put(posX, posY, posZ, blockCacheEntry)) {
        // A state that could not be retained must be sampled again.
        watched.set(null);
      }
    }
    return blockCacheEntry;
  }

  @Override
  public boolean isClientSpeculatingAt(int posX, int posY, int posZ) {
    return speculationKeys.contains(bigKey(posX, posY, posZ));
  }

  @Override
  public void setClientSpeculationValue(World world, int posX, int posY, int posZ, Material type, int variant, int seq) {
    User user = UserRepository.userOf(player);
    BlockCacheEntry blockCacheEntry;
    if (type == Material.AIR || !WorldHeight.contains(world, posY)) {
      blockCacheEntry = BlockCacheEntry.empty();
    } else {
      BlockShape outlineShape = shapeResolver.outlineShapeOf(world, user, type, variant, posX, posY, posZ);
      BlockShape collisionShape = shapeResolver.collisionShapeOf(world, user, type, variant, posX, posY, posZ);
      blockCacheEntry = new BlockCacheEntry(outlineShape, collisionShape, type, variant);
    }
    BlockPosition position = BlockPosition.of(posX, posY, posZ);
    speculativeSequenceNumbers.compute(position, (key, old) -> old == null || seq > old ? seq : old);
    // ClientLevel retains the old state only for the first prediction at this position.
    speculativeHeads.putIfAbsent(position, blockCacheEntry);
    speculationKeys.add(bigKey(posX, posY, posZ));
    if (IntaveControl.BLOCK_CACHE_DEBUG || user.receives(MessageChannel.DEBUG_BLOCK_CACHE)) {
      user.sendMessage(ChatColor.LIGHT_PURPLE + "SPECULATING " + ChatColor.AQUA+ type + ChatColor.LIGHT_PURPLE + " at " + ChatColor.GRAY + position + " sequence=" + seq);
      Modules.debugBoxes().recordBlockCacheEvent(user, position, "Speculating " + type + " #" + seq);
    }
  }

  @Override
  public boolean updateClientSpeculationValue(World world, int posX, int posY, int posZ, Material type, int variant) {
    if (speculativeHeads.isEmpty()) {
      return false;
    }
    BlockPosition position = BlockPosition.of(posX, posY, posZ);
    if (!speculativeHeads.containsKey(position)) {
      return false;
    }
    User user = UserRepository.userOf(player);
    BlockCacheEntry blockCacheEntry;
    if (type == Material.AIR || !WorldHeight.contains(world, posY)) {
      blockCacheEntry = BlockCacheEntry.empty();
    } else {
      BlockShape outlineShape = shapeResolver.outlineShapeOf(world, user, type, variant, posX, posY, posZ);
      BlockShape collisionShape = shapeResolver.collisionShapeOf(world, user, type, variant, posX, posY, posZ);
      blockCacheEntry = new BlockCacheEntry(outlineShape, collisionShape, type, variant);
    }
    // Server block updates change the retained state, never the prediction's sequence.
    return speculativeHeads.replace(position, blockCacheEntry) != null;
  }

  @Override
  public void undoClientSpeculation(World world, int posX, int posY, int posZ) {
    BlockPosition blockPos = BlockPosition.of(posX, posY, posZ);
    speculativeHeads.remove(blockPos);
    speculativeSequenceNumbers.remove(blockPos);
    speculationKeys.remove(bigKey(posX, posY, posZ));
  }

  @Override
  public void moveClientSpeculationsToOverride(World world, int seqReq) {
    for (Map.Entry<BlockPosition, BlockCacheEntry> speculativeHead : speculativeHeads.entrySet()) {
      BlockPosition blockPosition = speculativeHead.getKey();
      BlockCacheEntry blockCacheEntry = speculativeHead.getValue();
      int sequenceNumber = speculativeSequenceNumbers.getOrDefault(blockPosition, -1);
      int posX = blockPosition.getX();
      int posY = blockPosition.getY();
      int posZ = blockPosition.getZ();
      if (sequenceNumber > seqReq) {
        User user = UserRepository.userOf(player);
        if (IntaveControl.BLOCK_CACHE_DEBUG || user.receives(MessageChannel.DEBUG_BLOCK_CACHE)) {
          user.sendMessage(ChatColor.LIGHT_PURPLE + "SKIP APPLYING " + ChatColor.AQUA + blockCacheEntry.type() + ChatColor.LIGHT_PURPLE + " at " + ChatColor.GRAY + blockPosition + " " + sequenceNumber + " > " + seqReq);
          Modules.debugBoxes().recordBlockCacheEvent(user, blockPosition, "Skipped " + blockCacheEntry.type() + " #" + sequenceNumber + " > #" + seqReq);
        }
        continue;
      }
      unlockOverride(posX, posY, posZ);
      override(world, posX, posY, posZ, blockCacheEntry.type(), blockCacheEntry.variantIndex(), "CL_SPEC_FIN_" + sequenceNumber);
      invalidateCacheAround(posX, posY, posZ);
      speculativeHeads.remove(blockPosition);
      speculationKeys.remove(bigKey(posX, posY, posZ));
    }
    speculativeSequenceNumbers.entrySet().removeIf(entry -> entry.getValue() <= seqReq);
  }

  private BlockCacheEntry resolveStateAt(World world, Block block, int posX, int posY, int posZ) {
    User user = UserRepository.userOf(player);
    Material source = BlockTypeAccess.typeAccess(block);
    Material type = BlockTypeAccess.translate(user, source);
    if (type == Material.AIR) {
      return BlockCacheEntry.empty();
    } else {
      ShapeAccessFlowStudy.incremLookups();
      int variant = BlockVariantNativeAccess.variantAccess(block, source, type);
      BlockShape outlineShape = shapeResolver.outlineShapeOf(world, user, type, variant, posX, posY, posZ);
      BlockShape collisionShape = shapeResolver.collisionShapeOf(world, user, type, variant, posX, posY, posZ);
      return new BlockCacheEntry(outlineShape, collisionShape, type, variant);
    }
  }

  @Override
  public void invalidateAll() {
    replacementCache.clear();
    invalidateCache();
    speculativeHeads.clear();
    speculativeSequenceNumbers.clear();
    speculationKeys.clear();
  }

  @Override
  public void invalidateCache() {
    blockCache.clear();
    watched.set(null);
  }

  @Override
  public void invalidateCacheAt(int posX, int posY, int posZ) {
    blockCache.remove(posX, posY, posZ);
    invalidateRegionAt(posX, posY, posZ);
  }

  @Override
  public void override(World world, int posX, int posY, int posZ, Material type, int variant, String reason) {
    User user = UserRepository.userOf(player);
    BlockCacheEntry blockCacheEntry;
    if (type == Material.AIR || !WorldHeight.contains(world, posY)) {
      blockCacheEntry = BlockCacheEntry.empty();
    } else {
      BlockShape outlineShape = shapeResolver.outlineShapeOf(world, user, type, variant, posX, posY, posZ);
      BlockShape collisionShape = shapeResolver.collisionShapeOf(world, user, type, variant, posX, posY, posZ);
      blockCacheEntry = new BlockCacheEntry(outlineShape, collisionShape, type, variant);
    }
    BlockPosition position = BlockPosition.of(posX, posY, posZ);
    replacementCache.insert(position, blockCacheEntry);
    invalidateRegionAt(posX, posY, posZ);
    if (IntaveControl.BLOCK_CACHE_DEBUG || user.receives(MessageChannel.DEBUG_BLOCK_CACHE)) {
      user.sendMessage(ChatColor.LIGHT_PURPLE + "OVERRIDE " + ChatColor.AQUA  + type + ChatColor.LIGHT_PURPLE + " at " + ChatColor.GRAY + position + ChatColor.LIGHT_PURPLE + " for " + ChatColor.RED + reason);
      Modules.debugBoxes().recordBlockCacheEvent(user, position, "Override " + type + " (" + reason + ")");
    }
  }

  @Override
  public void invalidateOverridesInBounds(int chunkXMinPos, int chunkXMaxPos, int chunkZMinPos, int chunkZMaxPos) {
    if (replacementCache.chunkReset(chunkXMinPos, chunkXMaxPos, chunkZMinPos, chunkZMaxPos)) {
      watched.set(null);
    }
  }

  @Override
  public boolean hasOverridesInBounds(int chunkXMinPos, int chunkXMaxPos, int chunkZMinPos, int chunkZMaxPos) {
    return replacementCache.hasOverridesInBounds(chunkXMinPos, chunkXMaxPos, chunkZMinPos, chunkZMaxPos);
  }

  @Override
  public boolean currentlyInOverride(int posX, int posY, int posZ) {
    long key = bigKey(posX, posY, posZ);
    return replacementCache.contains(key);
  }

  @Override
  public void lockOverride(int posX, int posY, int posZ) {
    BlockPosition position = BlockPosition.of(posX, posY, posZ);
    replacementCache.lock(position);
    User user = UserRepository.userOf(player);
    if (IntaveControl.BLOCK_CACHE_DEBUG || user.receives(MessageChannel.DEBUG_BLOCK_CACHE)) {
      user.sendMessage(ChatColor.LIGHT_PURPLE + "LOCK " + ChatColor.GRAY + position);
      Modules.debugBoxes().recordBlockCacheEvent(user, position, "Lock");
    }
  }

  @Override
  public void unlockOverride(int posX, int posY, int posZ) {
    if (!replacementCache.hasLocks()) {
      return;
    }
    BlockPosition position = BlockPosition.of(posX, posY, posZ);
    if (replacementCache.unlock(position)) {
      User user = UserRepository.userOf(player);
      if (IntaveControl.BLOCK_CACHE_DEBUG || user.receives(MessageChannel.DEBUG_BLOCK_CACHE)) {
        user.sendMessage(ChatColor.LIGHT_PURPLE + "UNLOCK " + ChatColor.GRAY + position);
        Modules.debugBoxes().recordBlockCacheEvent(user, position, "Unlock");
      }
    }
  }

  @Override
  public void invalidateOverride(int posX, int posY, int posZ) {
    long key = bigKey(posX, posY, posZ);
    if (replacementCache.remove(key)) {
      invalidateRegionAt(posX, posY, posZ);
    }
  }

  private long lastPurge = System.currentTimeMillis();

  public void purgeOverrides() {
    if (System.currentTimeMillis() - lastPurge > PURGE_INTERVAL_MILLIS) {
      lastPurge = System.currentTimeMillis();
      if (replacementCache.internalRefresh()) {
        watched.set(null);
      }
    }
  }

  @Override
  public int numOfIndexedReplacements() {
    return replacementCache.indexedSize();
  }

  @Override
  public int numOfLocatedReplacements() {
    return replacementCache.locatedSize();
  }

  private static long bigKey(BlockPosition location) {
    return bigKey(location.getX(), location.getY(), location.getZ());
  }

  private static long bigKey(int posX, int posY, int posZ) {
    return (posX & 0x3fffffL) << 42 | (posY & 0xfffffL) | (posZ & 0x3fffffL) << 20;
  }
}

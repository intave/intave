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

import de.jpx3.intave.block.access.VolatileBlockAccess;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.ShapeResolverPipeline;
import de.jpx3.intave.block.type.BlockTypeAccess;
import de.jpx3.intave.block.variant.BlockVariantNativeAccess;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.world.WorldHeight;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

final class PassthroughBlockCache implements BlockCache {
  private final Player player;
  private final ShapeResolverPipeline resolver;

  public PassthroughBlockCache(Player player, ShapeResolverPipeline resolver) {
    this.player = player;
    this.resolver = resolver;
  }

  @Override
  public WorldHeight.Bounds heightBounds() {
    return WorldHeight.bounds(player.getWorld());
  }

  @Override
  public @NotNull BlockShape outlineShapeAt(int posX, int posY, int posZ) {
    Block block = VolatileBlockAccess.blockAccess(player.getWorld(), posX, posY, posZ);
    Material type = BlockTypeAccess.typeAccess(block);
    int variant = BlockVariantNativeAccess.variantAccess(block, type);
    User user = UserRepository.userOf(player);

    return resolver.outlineShapeOf(
      player.getWorld(), user, type, variant, posX, posY, posZ
    );
  }

  @Override
  public @NotNull BlockShape collisionShapeAt(int posX, int posY, int posZ) {
    Block block = VolatileBlockAccess.blockAccess(player.getWorld(), posX, posY, posZ);
    Material type = BlockTypeAccess.typeAccess(block);
    int variant = BlockVariantNativeAccess.variantAccess(block, type);
    User user = UserRepository.userOf(player);

    return resolver.collisionShapeOf(
      player.getWorld(), user, type, variant, posX, posY, posZ
    );
  }

  @Override
  public @NotNull Material typeAt(int posX, int posY, int posZ) {
    return BlockTypeAccess.typeAccess(VolatileBlockAccess.blockAccess(player.getWorld(), posX, posY, posZ));
  }

  @Override
  public int variantIndexAt(int posX, int posY, int posZ) {
    Block block = VolatileBlockAccess.blockAccess(player.getWorld(), posX, posY, posZ);
    return BlockVariantNativeAccess.variantAccess(block, BlockTypeAccess.typeAccess(block));
  }

  @Override
  public boolean isClientSpeculatingAt(int posX, int posY, int posZ) {
    return false;
  }

  @Override
  public void setClientSpeculationValue(World world, int posX, int posY, int posZ, Material type, int variant, int seq) {

  }

  @Override
  public void undoClientSpeculation(World world, int posX, int posY, int posZ) {

  }

  @Override
  public void moveClientSpeculationsToOverride(World world, int seq) {

  }

  @Override
  public void invalidateAll() {

  }

  @Override
  public void invalidateCache() {

  }

  @Override
  public void invalidateCacheAt(int posX, int posY, int posZ) {

  }

  @Override
  public boolean currentlyInOverride(int posX, int posY, int posZ) {
    return false;
  }

  @Override
  public void lockOverride(int posX, int posY, int posZ) {

  }

  @Override
  public void unlockOverride(int posX, int posY, int posZ) {

  }

  @Override
  public void invalidateOverride(int posX, int posY, int posZ) {

  }

  @Override
  public int numOfIndexedReplacements() {
    return 0;
  }

  @Override
  public int numOfLocatedReplacements() {
    return 0;
  }

  @Override
  public void override(World world, int posX, int posY, int posZ, Material type, int variant) {

  }

  @Override
  public void invalidateOverridesInBounds(int chunkXMinPos, int chunkXMaxPos, int chunkZMinPos, int chunkZMaxPos) {

  }

  @Override
  public boolean hasOverridesInBounds(int chunkXMinPos, int chunkXMaxPos, int chunkZMinPos, int chunkZMaxPos) {
    return false;
  }
}

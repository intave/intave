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

import de.jpx3.intave.world.WorldHeight;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.plugin.Plugin;

import java.lang.ref.Reference;
import java.lang.ref.WeakReference;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

public class FakeFallbackBlock implements Block {
  private final Reference<World> worldReference;

  public FakeFallbackBlock(World world) {
    this.worldReference = new WeakReference<>(world);
  }

  @Override
  public byte getData() {
    return 0;
  }

  @Override
  public Block getRelative(int x, int y, int z) {
    return this;
  }

  @Override
  public Block getRelative(BlockFace blockFace) {
    return this;
  }

  @Override
  public Block getRelative(BlockFace blockFace, int i) {
    return this;
  }

  @Override
  public Material getType() {
    return Material.AIR;
  }

  @Override
  public int getTypeId() {
    return 0;
  }

  @Override
  public byte getLightLevel() {
    return 0;
  }

  @Override
  public byte getLightFromSky() {
    return 0;
  }

  @Override
  public byte getLightFromBlocks() {
    return 0;
  }

  @Override
  public World getWorld() {
    return worldReference.get();
  }

  @Override
  public int getX() {
    return getWorld().getSpawnLocation().getBlockX();
  }

  @Override
  public int getY() {
    return WorldHeight.minimum(getWorld()) - 1;
  }

  @Override
  public int getZ() {
    return getWorld().getSpawnLocation().getBlockZ();
  }

  @Override
  public Location getLocation() {
    return new Location(
      getWorld(),
      getX(),
      getY(),
      getZ()
    );
  }

  @Override
  public Location getLocation(Location location) {
    return location;
  }

  @Override
  public Chunk getChunk() {
    throw new UnsupportedOperationException("An intermediate block does not have a bukkit chunk");
  }

  @Override
  public void setData(byte b) {
    throw new UnsupportedOperationException("An intermediate block is not allowed to be changed");
  }

  @Override
  public void setData(byte b, boolean b1) {
    throw new UnsupportedOperationException("An intermediate block is not allowed to be changed");
  }

  @Override
  public void setType(Material material) {
    throw new UnsupportedOperationException("An intermediate block is not allowed to be changed");
  }

  @Override
  public void setType(Material material, boolean b) {
    throw new UnsupportedOperationException("An intermediate block is not allowed to be changed");
  }

  @Override
  public boolean setTypeId(int i) {
    throw new UnsupportedOperationException("An intermediate block is not allowed to be changed");
  }

  @Override
  public boolean setTypeId(int i, boolean b) {
    throw new UnsupportedOperationException("An intermediate block is not allowed to be changed");
  }

  @Override
  public boolean setTypeIdAndData(int i, byte b, boolean b1) {
    throw new UnsupportedOperationException("An intermediate block is not allowed to be changed");
  }

  @Override
  public BlockFace getFace(Block block) {
    return BlockFace.SELF;
  }

  @Override
  public BlockState getState() {
    throw new UnsupportedOperationException("An intermediate block does not have a bukkit state");
  }

  @Override
  public Biome getBiome() {
    return Biome.values()[0];
  }

  @Override
  public void setBiome(Biome biome) {
    throw new UnsupportedOperationException("An intermediate block is not allowed to be changed");
  }

  @Override
  public boolean isBlockPowered() {
    return false;
  }

  @Override
  public boolean isBlockIndirectlyPowered() {
    return false;
  }

  @Override
  public boolean isBlockFacePowered(BlockFace blockFace) {
    return false;
  }

  @Override
  public boolean isBlockFaceIndirectlyPowered(BlockFace blockFace) {
    return false;
  }

  @Override
  public int getBlockPower(BlockFace blockFace) {
    return 0;
  }

  @Override
  public int getBlockPower() {
    return 0;
  }

  @Override
  public boolean isEmpty() {
    return true;
  }

  @Override
  public boolean isLiquid() {
    return false;
  }

  @Override
  public double getTemperature() {
    return 0;
  }

  @Override
  public double getHumidity() {
    return 0;
  }

  @Override
  public PistonMoveReaction getPistonMoveReaction() {
    return PistonMoveReaction.BLOCK;
  }

  @Override
  public boolean breakNaturally() {
    return false;
  }

  @Override
  public boolean breakNaturally(ItemStack itemStack) {
    return false;
  }

  @Override
  public Collection<ItemStack> getDrops() {
    return Collections.emptyList();
  }

  @Override
  public Collection<ItemStack> getDrops(ItemStack itemStack) {
    return Collections.emptyList();
  }

  @Override
  public void setMetadata(String s, MetadataValue metadataValue) {

  }

  @Override
  public List<MetadataValue> getMetadata(String s) {
    return Collections.emptyList();
  }

  @Override
  public boolean hasMetadata(String s) {
    return false;
  }

  @Override
  public void removeMetadata(String s, Plugin plugin) {

  }
}

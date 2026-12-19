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

import de.jpx3.intave.klass.rewrite.PatchyAutoTranslation;
import de.jpx3.intave.klass.rewrite.PatchyTranslateParameters;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import net.minecraft.server.v1_8_R3.BlockSnow;
import net.minecraft.server.v1_8_R3.IBlockData;
import net.minecraft.server.v1_8_R3.WorldServer;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.v1_8_R3.CraftWorld;
import org.bukkit.craftbukkit.v1_8_R3.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

@PatchyAutoTranslation
public final class v8BlockAccessor implements BlockAccessor {
  @Override
  public Material typeOf(Block block) {
    return block.getType();
  }

  @Override
  public int variantIndexOf(Block block) {
    return block.getData();
  }

  @Override
  @PatchyAutoTranslation
  public Object nativeVariantOf(Block block) {
    Material type = block.getType();
    byte variant = block.getData();
    return net.minecraft.server.v1_8_R3.Block.getByCombinedId(type.getId() | (variant & 0xF) << 12);
  }

  @Override
  @PatchyAutoTranslation
  public Object nativeVariantBy(int blockId) {
    return net.minecraft.server.v1_8_R3.Block.getById(blockId);
  }

  @Override
  @PatchyAutoTranslation
  public float blockDamage(World world, Player player, ItemStack itemInHand, BlockPosition blockPosition) {
    WorldServer worldServer = ((CraftWorld) world).getHandle();
    net.minecraft.server.v1_8_R3.BlockPosition blockposition = new net.minecraft.server.v1_8_R3.BlockPosition(blockPosition.getX(), blockPosition.getY(), blockPosition.getZ());
    User user = UserRepository.userOf(player);
    IBlockData rawVariant = (IBlockData) VolatileBlockAccess.rawVariantAccess(user, world, blockPosition);
    return rawVariant.getBlock().getDamage(((CraftPlayer) player).getHandle(), worldServer, blockposition);
  }

  @Override
  @PatchyAutoTranslation
  public boolean replacementPlace(World world, Player player, BlockPosition blockPosition) {
    WorldServer worldServer = ((CraftWorld) world).getHandle();
    net.minecraft.server.v1_8_R3.BlockPosition blockposition = new net.minecraft.server.v1_8_R3.BlockPosition(blockPosition.getX(), blockPosition.getY(), blockPosition.getZ());
    User user = UserRepository.userOf(player);
    IBlockData rawVariant = (IBlockData) VolatileBlockAccess.rawVariantAccess(user, world, blockPosition);
    return replacementPlace(worldServer, blockposition, rawVariant);
  }

  @PatchyAutoTranslation
  @PatchyTranslateParameters
  private boolean replacementPlace(
    WorldServer worldServer, net.minecraft.server.v1_8_R3.BlockPosition blockposition, IBlockData rawVariant
  ) {
    // BlockSnow.a reads layers from the live world, which may no longer match the player's block.
    if (rawVariant.getBlock() instanceof BlockSnow) {
      return rawVariant.get(BlockSnow.LAYERS) == 1;
    }
    return rawVariant.getBlock().a(worldServer, blockposition);
  }
}

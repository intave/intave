package de.jpx3.intave.block.variant.index;

import de.jpx3.intave.klass.rewrite.PatchyAutoTranslation;
import net.minecraft.server.v1_14_R1.Block;
import org.bukkit.Material;
import org.bukkit.craftbukkit.v1_14_R1.util.CraftMagicNumbers;

import java.util.Map;

class ModernIndexer implements Indexer {
  @Override
  @PatchyAutoTranslation
  public Map<Object, Integer> index(Material type) {
    Block block = CraftMagicNumbers.getBlock(type);
    return Indexer.indexStates(block.getBlockData(), block.getStates().a());
  }
}

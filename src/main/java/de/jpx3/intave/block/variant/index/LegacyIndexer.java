package de.jpx3.intave.block.variant.index;

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.klass.rewrite.PatchyAutoTranslation;
import net.minecraft.server.v1_8_R3.Block;
import net.minecraft.server.v1_8_R3.IBlockData;
import org.bukkit.Material;

import java.util.HashMap;
import java.util.Map;

class LegacyIndexer implements Indexer {
  @Override
  @PatchyAutoTranslation
  public Map<Object, Integer> index(Material type) {
    Block block = Block.getById(type.getId());
    Map<Object, Integer> index = new HashMap<>();
    try {
      for (IBlockData blockData : block.P().a()) {
        index.put(blockData, block.toLegacyData(blockData));
      }
    } catch (Exception exception) {
      IntaveLogger.report("Failed to index legacy block data", exception);
    }
    return index;
  }
}

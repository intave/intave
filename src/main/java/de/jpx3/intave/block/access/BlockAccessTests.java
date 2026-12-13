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

import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.block.state.BlockStates;
import de.jpx3.intave.block.type.MaterialSearch;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.MaterialAndVariant;
import de.jpx3.intave.test.*;
import de.jpx3.intave.version.ServerProtocolVersion;
import de.jpx3.intave.world.chunk.ChunkProviderServerAccess;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.v1_8_R3.util.LongHashSet;
import org.bukkit.inventory.ItemStack;

import java.util.Set;

public final class BlockAccessTests extends IntegrationTests {
  private Block block, blockBelow;
  private BlockStorage priorMaterial, priorMaterialBelow;
  private final Set<Material> blacklistedMaterials = MaterialSearch.materialsThatContain("REDSTONE", "BED", "SOIL", "GRASS_PATH", "EGG", "SCULK");

  public BlockAccessTests() {
    super("BA");
  }

  @Before
  public void setup() {
    World world = Bukkit.getWorlds().get(0);
    block = world.getBlockAt(0, 1, 0);
    blockBelow = world.getBlockAt(0, 0, 0);
    priorMaterial = BlockStorage.store(block);
    priorMaterialBelow = BlockStorage.store(blockBelow);
    block.setType(Material.AIR);
    blockBelow.setType(Material.BEDROCK);
  }

  @Test(
    testCode = "A",
    severity = Severity.ERROR
  )
  public void testBlockTypes() {
    ItemStack diamondPickaxe = new ItemStack(Material.DIAMOND_PICKAXE);
    BlockPosition blockPosition = new BlockPosition(0, 1, 0);

    for (Material value : Material.values()) {
      if (value.isBlock() && !blacklistedMaterials.contains(value)) {
        block.setType(value, false);
        if (block.getType() == Material.OBSIDIAN) {
          // oh yes that happens
          continue;
        }
        assertEquals(value, block.getType());
        assertEquals(value, BlockAccess.global().typeOf(block));
        try {
          BlockAccess.global().blockDamage(block.getWorld(), null, diamondPickaxe, blockPosition);
        } catch (NullPointerException e) {
          // pass test
        }
        try {
          BlockAccess.global().replacementPlace(block.getWorld(), null, blockPosition);
        } catch (NullPointerException e) {
          // pass test
        }
      }
    }
  }

  @After
  public void tearDown() {
    priorMaterial.restore();
    priorMaterialBelow.restore();
  }

  @Test(testCode = "queued-unload", severity = Severity.ERROR)
  public void legacyBlockReadPreservesPendingUnload() throws ReflectiveOperationException {
    if (MinecraftVersions.VER1_9_0.atOrAbove()) {
      return;
    }
    World world = block.getWorld();
    Object provider = ChunkProviderServerAccess.chunkProviderServerOf(world);
    Object queue = provider.getClass().getField("unloadQueue").get(provider);
    if (!(queue instanceof LongHashSet)) {
      return; // Some forks use a different queue implementation.
    }
    LongHashSet unloads = (LongHashSet) queue;
    boolean added = unloads.add(0, 0);
    try {
      Block read = VolatileBlockAccess.blockAccess(world, 13, 64, 7);
      assertEquals(13, read.getX());
      assertEquals(64, read.getY());
      assertEquals(7, read.getZ());
      assertSame(read.getChunk(), BlockWrapper.emit(null, read).getChunk());
      assertTrue(unloads.contains(0, 0));
    } finally {
      if (added) {
        unloads.remove(0, 0);
      }
    }
  }

  @Test(testCode = "wire-state", severity = Severity.ERROR)
  public void readsPlacedBlockWireState() {
    block.setType(Material.FURNACE, false);
    BlockAccessor access = BlockAccess.global();
    MaterialAndVariant resolved = BlockStates.materialAndVariantOf(ServerProtocolVersion.current(), access.wireStateId(block))
      .orElseThrow(() -> new AssertionError("Unable to resolve the placed furnace's wire state"));
    assertEquals(block.getType(), resolved.material());
    assertEquals(access.variantIndexOf(block), resolved.variantId());
  }
}

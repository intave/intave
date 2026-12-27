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

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.cache.BlockCache;
import de.jpx3.intave.block.cache.BlockCaches;
import de.jpx3.intave.block.type.BlockTypeAccess;
import de.jpx3.intave.block.type.MaterialSearch;
import de.jpx3.intave.block.variant.BlockVariantNativeAccess;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.test.*;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ServerProtocolVersion;
import de.jpx3.intave.world.chunk.ChunkProviderServerAccess;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.v1_8_R3.util.LongHashSet;
import org.bukkit.entity.Player;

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
    for (Material value : Material.values()) {
      if (value.isBlock() && !blacklistedMaterials.contains(value)) {
        // Older servers can retain the previous tile entity across a direct block swap.
        if (MinecraftVersions.VER1_15_0.below()) {
          block.setType(Material.AIR, false);
        }
        block.setType(value, false);
        if (block.getType() == Material.OBSIDIAN) {
          // oh yes that happens
          continue;
        }
        assertEquals(value, block.getType());
        assertEquals(value, BlockTypeAccess.typeAccess(block));
      }
    }
  }

  @After
  public void tearDown() {
    block.setType(Material.AIR, false);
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
      assertSame(block.getChunk(), read.getChunk());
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
    int wireId = BlockVariantNativeAccess.wireStateId(block);
    assertSame(de.jpx3.intave.block.type.Material.FURNACE, Blocks.forProtocol(ServerProtocolVersion.current()).stateById(wireId).material());
  }

  @Test(testCode = "placement", severity = Severity.ERROR)
  public void placementUsesTheTargetState() {
    World world = block.getWorld();
    Player player = FakePlayerFactory.createPlayer((method, args) -> method.equals("getWorld") ? world : null);
    BlockCache cache = BlockCaches.passthroughCacheWithNativeDrill(player);
    User user = UserFactory.createTestUserFor(player, (ignored, key) -> key.equals("blockCache") ? cache : null);
    BlockPosition target = new BlockPosition(0, 1, 0);
    block.setType(Material.AIR, false);
    assertTrue(BlockInteractionAccess.replacedOnPlacement(user, world, target, Material.STONE));
    block.setType(Material.STONE, false);
    assertFalse(BlockInteractionAccess.replacedOnPlacement(user, world, target, Material.DIRT));
    if (MinecraftVersions.VER1_13_0.atOrAbove()) {
      Material fern = Material.valueOf("FERN");
      block.setType(fern, false);
      assertTrue(BlockInteractionAccess.replacedOnPlacement(user, world, target, Material.STONE));
      assertFalse(BlockInteractionAccess.replacedOnPlacement(user, world, target, fern));
    }
  }
}

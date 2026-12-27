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

package de.jpx3.intave.block.state;

import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.MaterialSearch;
import de.jpx3.intave.block.variant.BlockVariantRegister;
import de.jpx3.intave.klass.Lookup;
import de.jpx3.intave.test.IntegrationTests;
import de.jpx3.intave.test.Severity;
import de.jpx3.intave.test.Test;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ServerProtocolVersion;
import org.bukkit.Material;

public final class BlockStateMaterialTests extends IntegrationTests {
  public BlockStateMaterialTests() {
    super("BS");
  }

  public static Iterable<Material> blockMaterials() {
    return MaterialSearch.filterBy(material -> material.isBlock() && !material.name().startsWith("LEGACY_"));
  }

  @Test(testCode = "default", severity = Severity.ERROR, parameters = "blockMaterials")
  public void resolvesDefaultState(Material material) throws ReflectiveOperationException {
    Object block = nativeBlock(material);
    if (MinecraftVersions.VER1_13_0.below()) {
      assertLegacyState(block, 0);
    } else {
      Object state = Lookup.serverMethod("Block", "getBlockData", Lookup.serverClass("IBlockData")).invoke(block);
      assertEquals(0, BlockVariantRegister.variantIndexOf(material, state));
      assertSame(state, BlockVariantRegister.rawVariantOf(material, 0));
      assertNativeState(state);
    }
  }

  @Test(testCode = "stairs", severity = Severity.ERROR)
  public void resolvesStairVariants() throws ReflectiveOperationException {
    if (MinecraftVersions.VER1_13_0.atOrAbove()) {
      Material stairs = Material.valueOf("OAK_STAIRS");
      for (int id : BlockVariantRegister.variantIdsOf(stairs)) {
        assertNativeState(BlockVariantRegister.rawVariantOf(stairs, id));
      }
    } else {
      Material stairs = Material.valueOf("WOOD_STAIRS");
      Object block = nativeBlock(stairs);
      for (int metadata = 0; metadata < 8; metadata++) {
        assertLegacyState(block, metadata);
      }
    }
  }

  private Object nativeBlock(Material material) throws ReflectiveOperationException {
    return Lookup.craftBukkitClass("util.CraftMagicNumbers").getMethod("getBlock", Material.class).invoke(null, material);
  }

  private void assertLegacyState(Object block, int metadata) throws ReflectiveOperationException {
    Class<?> blockType = Lookup.serverClass("Block");
    Object state = blockType.getMethod("fromLegacyData", int.class).invoke(block, metadata);
    int variant = (int) blockType.getMethod("toLegacyData", Lookup.serverClass("IBlockData")).invoke(block, state);
    // Single-block updates use the state registry. Some blocks normalize the requested metadata.
    boolean v8 = MinecraftVersions.VER1_9_0.below();
    Object registry = blockType.getField(v8 ? "d" : "REGISTRY_ID").get(null);
    int wireId = (int) registry.getClass().getMethod(v8 ? "b" : "getId", Object.class).invoke(registry, state);
    assertEquals(variant, Blocks.forProtocol(ServerProtocolVersion.current()).legacyVariantId(wireId));
  }

  private void assertNativeState(Object state) throws ReflectiveOperationException {
    int wireId = (int) Lookup.serverMethod("Block", "getCombinedId", new Class<?>[]{Lookup.serverClass("IBlockData")}, int.class)
      .invoke(null, state);
    BlockRegistry registry = Blocks.forProtocol(ServerProtocolVersion.current());
    assertEquals(wireId, registry.stateId(registry.stateById(wireId)));
  }
}

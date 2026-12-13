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

import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.block.type.MaterialSearch;
import de.jpx3.intave.block.variant.BlockVariantRegister;
import de.jpx3.intave.klass.Lookup;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BlockUpdate;
import de.jpx3.intave.share.MaterialAndVariant;
import de.jpx3.intave.test.IntegrationTests;
import de.jpx3.intave.test.Severity;
import de.jpx3.intave.test.Test;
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
      assertLegacyState(material, block, 0);
    } else {
      Object state = Lookup.serverMethod("Block", "getBlockData", Lookup.serverClass("IBlockData")).invoke(block);
      assertEquals(0, BlockVariantRegister.variantIndexOf(material, state));
      assertSame(state, BlockVariantRegister.rawVariantOf(material, 0));
      assertNativeState(material, state);
    }
  }

  @Test(testCode = "stairs", severity = Severity.ERROR)
  public void resolvesStairVariants() throws ReflectiveOperationException {
    if (MinecraftVersions.VER1_13_0.atOrAbove()) {
      Material stairs = Material.valueOf("OAK_STAIRS");
      for (int id : BlockVariantRegister.variantIdsOf(stairs)) {
        assertNativeState(stairs, BlockVariantRegister.rawVariantOf(stairs, id));
      }
    } else {
      Material stairs = Material.valueOf("WOOD_STAIRS");
      Object block = nativeBlock(stairs);
      for (int metadata = 0; metadata < 8; metadata++) {
        assertLegacyState(stairs, block, metadata);
      }
    }
  }

  private Object nativeBlock(Material material) throws ReflectiveOperationException {
    return Lookup.craftBukkitClass("util.CraftMagicNumbers").getMethod("getBlock", Material.class).invoke(null, material);
  }

  private void assertLegacyState(Material material, Object block, int metadata) throws ReflectiveOperationException {
    Class<?> blockType = Lookup.serverClass("Block");
    Object state = blockType.getMethod("fromLegacyData", int.class).invoke(block, metadata);
    int variant = (int) blockType.getMethod("toLegacyData", Lookup.serverClass("IBlockData")).invoke(block, state);
    // Single-block updates use the state registry. Some blocks normalize the requested metadata.
    boolean v8 = MinecraftVersions.VER1_9_0.below();
    Object registry = blockType.getField(v8 ? "d" : "REGISTRY_ID").get(null);
    int wireId = (int) registry.getClass().getMethod(v8 ? "b" : "getId", Object.class).invoke(registry, state);
    assertResolves(material, variant, wireId);
  }

  private void assertNativeState(Material material, Object state) throws ReflectiveOperationException {
    int wireId = (int) Lookup.serverMethod("Block", "getCombinedId", new Class<?>[]{Lookup.serverClass("IBlockData")}, int.class)
      .invoke(null, state);
    assertResolves(material, BlockVariantRegister.variantIndexOf(material, state), wireId);
  }

  private void assertResolves(Material material, int variant, int wireId) {
    BlockUpdate update = new BlockUpdate(new BlockPosition(0, 0, 0), wireId);
    MaterialAndVariant resolved = update.resolve().orElseThrow(() ->
      new AssertionError("No material for " + material + " at wire state " + wireId));
    assertEquals(new MaterialAndVariant(material, variant), resolved);
  }
}

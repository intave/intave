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

package de.jpx3.intave.check.interaction.interaction;

import de.jpx3.intave.block.cache.MockFullBlockStaticPlane;
import de.jpx3.intave.block.fluid.FluidResolver;
import de.jpx3.intave.block.fluid.Fluids;
import de.jpx3.intave.block.variant.BlockVariant;
import de.jpx3.intave.block.variant.BlockVariantRegister;
import de.jpx3.intave.check.interaction.InteractionTestSupport;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import org.bukkit.Material;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static de.jpx3.intave.version.ProtocolVersions.VER_1_16_4;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_17;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_11;
import static org.junit.jupiter.api.Assertions.*;

final class RailPlacementTest {
  @BeforeEach
  void setup() {
    MinecraftVersion.setCurrent(new MinecraftVersion("1.21.11"));
    FluidResolver resolver = Fluids::fluidStateOf;
    var source = resolver.select(true, false, false, true, false, 8F / 9F, 0);
    var flowing = resolver.select(true, false, false, false, false, 7F / 9F, 1);
    var lava = resolver.select(false, true, false, true, false, 8F / 9F, 0);
    Fluids.overrideFluids(Map.of(
      Material.WATER, Map.of(0, source, 1, flowing),
      Material.LAVA, Map.of(0, lava),
      Material.RAIL, Map.of(0, source, 12, source)
    ));
    BlockVariantRegister.overrideVariants(Map.of(Material.RAIL, Map.of(
      0, new Variant(0, Map.of("shape", "NORTH_SOUTH", "waterlogged", true)),
      7, new Variant(7, Map.of("shape", "NORTH_SOUTH", "waterlogged", false)),
      12, new Variant(12, Map.of("shape", "EAST_WEST", "waterlogged", true)),
      35, new Variant(35, Map.of("shape", "EAST_WEST", "waterlogged", false))
    )));
  }

  @AfterEach
  void cleanup() {
    BlockVariantRegister.overrideVariants(Map.of());
    Fluids.overrideFluids(Map.of());
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_21_4);
  }

  @Test
  void railPlacementUsesTheClickedBlockOnlyWhenReplaceable() throws ReflectiveOperationException {
    InteractionEmulator emulator = new InteractionTestSupport().interaction.emulator();
    var blocks = new MockFullBlockStaticPlane();
    BlockPosition target = new BlockPosition(-16, -32, 15);
    assertEquals(target, emulator.placementPosition(blocks, Material.RAIL, Direction.UP, target, true));
    assertEquals(new BlockPosition(-16, -31, 15),
      emulator.placementPosition(blocks, Material.RAIL, Direction.UP, target, false));
  }

  @Test
  void placingOverAirDoesNotIntroduceWaterWhenVariantZeroIsWet() {
    assertTrue(Fluids.fluidStateOf(Material.RAIL, 0).isOfWater());
    int variant = place(VER_1_21_11, -449.61472F, Material.AIR, 0);
    assertEquals(35, variant);
    assertTrue(Fluids.fluidStateOf(Material.RAIL, variant).isDry());
    assertEquals(7, place(VER_1_21_11, 0, Material.AIR, 0));
  }

  @Test
  void waterloggingRequiresSourceWater() {
    assertEquals(12, place(VER_1_21_11, 90, Material.WATER, 0));
    assertEquals(35, place(VER_1_21_11, 90, Material.WATER, 1));
    assertEquals(35, place(VER_1_21_11, 90, Material.LAVA, 0));
  }

  @Test
  void missingDryVariantDoesNotFallBackToWaterloggedZero() {
    BlockVariantRegister.overrideVariants(Map.of(Material.RAIL, Map.of(
      0, new Variant(0, Map.of("shape", "NORTH_SOUTH", "waterlogged", true))
    )));
    assertEquals(-1, place(VER_1_21_11, 0, Material.AIR, 0));
  }

  @Test
  void redstoneRailsStartUnpoweredAndUseThePlacementAxis() {
    var states = Map.<Integer, BlockVariant>of(
      0, new Variant(0, Map.of("shape", "NORTH_SOUTH", "powered", true, "waterlogged", true)),
      5, new Variant(5, Map.of("shape", "EAST_WEST", "powered", false, "waterlogged", false)),
      9, new Variant(9, Map.of("shape", "NORTH_SOUTH", "powered", false, "waterlogged", true))
    );
    for (Material rail : Set.of(Material.POWERED_RAIL, Material.DETECTOR_RAIL, Material.ACTIVATOR_RAIL)) {
      BlockVariantRegister.overrideVariants(Map.of(rail, states));
      assertEquals(5, InteractionEmulator.emulateBlockBehavior(
        VER_1_21_11, 45, rail, Direction.UP, Material.AIR, 0, 1).variantIndex());
      assertEquals(9, InteractionEmulator.emulateBlockBehavior(
        VER_1_21_11, Math.nextDown(45F), rail, Direction.UP, Material.WATER, 0, 1).variantIndex());
    }
  }

  @Test
  void waterloggingRequiresBothClientAndServerSupport() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_16_2);
    assertNull(InteractionEmulator.emulateBlockBehavior(
      VER_1_21_11, 90, Material.RAIL, Direction.UP, Material.WATER, 0, 1));

    MinecraftVersion.setCurrent(MinecraftVersions.VER1_17_0);
    assertEquals(7, place(VER_1_16_4, 0, Material.WATER, 0));
    assertEquals(0, place(VER_1_17, 0, Material.WATER, 0));
  }

  private static int place(int protocol, float yaw, Material replaced, int variant) {
    var result = InteractionEmulator.emulateBlockBehavior(protocol, yaw, Material.RAIL, Direction.UP, replaced, variant, 1);
    assertNotNull(result);
    assertEquals(Material.RAIL, result.type());
    return result.variantIndex();
  }

  private record Variant(int index, Map<String, Comparable<?>> properties) implements BlockVariant {
    public Set<String> propertyNames() { return properties.keySet(); }
    @SuppressWarnings("unchecked")
    public <T> T propertyOf(String name) { return (T) properties.get(name); }
    public <T extends Enum<T>> T enumProperty(Class<T> type, String name) {
      return Enum.valueOf(type, properties.get(name).toString());
    }
    public void dumpStates() {}
  }
}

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

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.RailShape;
import de.jpx3.intave.user.User;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.world.PacketTerrain;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static de.jpx3.intave.version.ProtocolVersions.*;
import static org.junit.jupiter.api.Assertions.*;

final class RailPlacementTest {
  private static final BlockPosition TARGET = new BlockPosition(-16, 32, 15);

  @BeforeEach
  void setup() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
  }

  @Test
  void railPlacementUsesTheClickedBlockOnlyWhenReplaceable() {
    User user = PacketTerrain.client(VER_1_21_11);
    PacketTerrain.put(user, TARGET, Material.STONE);
    assertEquals(TARGET.up(), BlockPlacement.resolve(user, Material.RAIL, TARGET, Direction.UP, 1).position);
    PacketTerrain.put(user, TARGET.up(), Material.STONE);
    assertNull(BlockPlacement.resolve(user, Material.RAIL, TARGET, Direction.UP, 1));
    PacketTerrain.put(user, TARGET, Material.WATER);
    assertEquals(TARGET, BlockPlacement.resolve(user, Material.RAIL, TARGET, Direction.UP, 1).position);
  }

  @Test
  void placingOverAirDoesNotIntroduceWater() {
    var state = place(VER_1_21_11, -449.61472F, Material.RAIL, Material.AIR, 0);
    assertTrue(state.fluid().isDry());
    assertEquals(RailShape.EAST_WEST, state.property(RAIL_SHAPE));
    assertEquals(RailShape.NORTH_SOUTH, place(VER_1_21_11, 0, Material.RAIL, Material.AIR, 0).property(RAIL_SHAPE));
  }

  @Test
  void waterloggingRequiresSourceWater() {
    assertTrue(place(VER_1_21_11, 90, Material.RAIL, Material.WATER, 0).fluid().isOfWater());
    assertTrue(place(VER_1_21_11, 90, Material.RAIL, Material.WATER, 1).fluid().isDry());
    assertTrue(place(VER_1_21_11, 90, Material.RAIL, Material.LAVA, 0).fluid().isDry());
  }

  @Test
  void redstoneRailsStartUnpoweredAndUseThePlacementAxis() {
    for (Material rail : List.of(Material.POWERED_RAIL, Material.DETECTOR_RAIL, Material.ACTIVATOR_RAIL)) {
      var dry = place(VER_1_21_11, 45, rail, Material.AIR, 0);
      assertEquals(RailShape.EAST_WEST, dry.property(RAIL_SHAPE_STRAIGHT));
      assertFalse(dry.property(POWERED));
      assertFalse(dry.property(WATERLOGGED));
      var wet = place(VER_1_21_11, Math.nextDown(45F), rail, Material.WATER, 0);
      assertEquals(RailShape.NORTH_SOUTH, wet.property(RAIL_SHAPE_STRAIGHT));
      assertFalse(wet.property(POWERED));
      assertTrue(wet.property(WATERLOGGED));
    }
  }

  @Test
  void railWaterloggingFollowsTheClientRegistry() {
    assertNull(place(VER_1_16_4, 0, Material.RAIL, Material.WATER, 0).property(WATERLOGGED));
    assertTrue(place(VER_1_17, 0, Material.RAIL, Material.WATER, 0).property(WATERLOGGED));
  }

  private static BlockState place(int protocol, float yaw, Material rail, Material replaced, int level) {
    User user = PacketTerrain.client(protocol);
    user.meta().movement().rotationYaw = yaw;
    var state = Blocks.forProtocol(protocol).get(replaced).defaultBlockState();
    PacketTerrain.put(user, TARGET, replaced.isLiquid() ? state.withProperty(LEVEL, level) : state);
    var result = BlockPlacement.resolve(user, rail, TARGET, Direction.UP, 1);
    assertNotNull(result);
    assertEquals(rail, result.state.material());
    return result.state;
  }
}

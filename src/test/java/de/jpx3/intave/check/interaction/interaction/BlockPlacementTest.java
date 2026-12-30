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
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.Axis;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Half;
import de.jpx3.intave.share.SlabType;
import de.jpx3.intave.share.StairsShape;
import de.jpx3.intave.share.WallSide;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.world.PacketTerrain;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.block.state.property.BlockStateProperties.*;
import static de.jpx3.intave.version.ProtocolVersions.*;
import static org.junit.jupiter.api.Assertions.*;

final class BlockPlacementTest {
  private static final BlockPosition TARGET = new BlockPosition(-1, 64, 0);

  @BeforeEach
  void setupVersion() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
  }

  @Test
  void unloadedAndOutOfBoundsPlacementsDoNotInventTerrain() {
    var user = PacketTerrain.client(VER_1_21);
    assertNull(BlockPlacement.resolve(user, Material.STONE, TARGET, Direction.UP, 1));
    PacketTerrain.put(user, TARGET, Material.STONE);
    assertNull(BlockPlacement.resolve(user, Material.STONE, TARGET, Direction.EAST, 0.5F));
    PacketTerrain.put(user, TARGET.east(), Material.AIR);
    assertEquals(TARGET.east(), BlockPlacement.resolve(user, Material.STONE, TARGET, Direction.EAST, 0.5F).position);
    var top = new BlockPosition(-1, 255, 0);
    PacketTerrain.put(user, top, Material.STONE);
    assertNull(BlockPlacement.resolve(user, Material.STONE, top, Direction.UP, 1));
  }

  @Test
  void orientationAndHalfFollowTheFaceAndPlayerAcrossVersions() {
    for (int protocol : new int[]{VER_1_8, VER_1_12, VER_1_13, VER_1_21, Blocks.LATEST_PROTOCOL}) {
      var user = PacketTerrain.client(protocol);
      user.meta().movement().rotationYaw = -90;
      PacketTerrain.put(user, TARGET, Material.STONE);
      var log = BlockPlacement.resolve(user, Material.OAK_LOG, TARGET, Direction.WEST, 0.75F);
      assertEquals(Axis.X_AXIS, log.state.property(AXIS));
      var stairs = BlockPlacement.resolve(user, Material.OAK_STAIRS, TARGET, Direction.WEST, 0.75F);
      assertEquals(Direction.EAST, stairs.state.property(HORIZONTAL_FACING));
      assertEquals(Half.TOP, stairs.state.property(HALF));
      var trapdoor = BlockPlacement.resolve(user, Material.OAK_TRAPDOOR, TARGET, Direction.SOUTH, 0.5F);
      assertEquals(Direction.SOUTH, trapdoor.state.property(HORIZONTAL_FACING));
      assertEquals(Half.BOTTOM, trapdoor.state.property(HALF));
      var gate = BlockPlacement.resolve(user, Material.OAK_FENCE_GATE, TARGET, Direction.UP, 1);
      assertEquals(Direction.EAST, gate.state.property(HORIZONTAL_FACING));
    }
  }

  @Test
  void neighboringPacketStatesDetermineStairCornersFenceConnectionsAndWallPosts() {
    var user = PacketTerrain.client(VER_1_21);
    PacketTerrain.put(user, TARGET, Material.WATER);
    user.meta().movement().rotationYaw = -90;
    var neighbor = Blocks.forProtocol(user.protocolVersion()).get(Material.STONE_STAIRS).defaultBlockState();
    PacketTerrain.put(user, TARGET.east(), neighbor.withProperty(HORIZONTAL_FACING, Direction.NORTH));
    var stairs = BlockPlacement.resolve(user, Material.OAK_STAIRS, TARGET, Direction.UP, 1);
    assertEquals(StairsShape.OUTER_LEFT, stairs.state.property(STAIRS_SHAPE));
    assertTrue(stairs.state.property(WATERLOGGED));
    PacketTerrain.put(user, TARGET.east(), Material.STONE);
    PacketTerrain.put(user, TARGET.west(), Material.STONE);
    var fence = BlockPlacement.resolve(user, Material.OAK_FENCE, TARGET, Direction.UP, 1);
    assertTrue(fence.state.property(EAST));
    assertTrue(fence.state.property(WEST));
    assertFalse(fence.state.property(NORTH));
    var wall = BlockPlacement.resolve(user, Material.COBBLESTONE_WALL, TARGET, Direction.UP, 1);
    assertEquals(WallSide.LOW, wall.state.property(EAST_WALL));
    assertEquals(WallSide.LOW, wall.state.property(WEST_WALL));
    assertFalse(wall.state.property(UP));
    assertEquals(Material.WATER, user.blocks().typeAt(TARGET));
    assertEquals(0, user.world().pendingPredictionCount());
  }

  @Test
  void slabMergesClearWaterAndRespectTheClickedHalf() {
    var user = PacketTerrain.client(VER_1_21);
    var slab = Blocks.forProtocol(user.protocolVersion()).get(Material.OAK_SLAB).defaultBlockState();
    PacketTerrain.put(user, TARGET, slab.withProperty(WATERLOGGED, true));
    var merged = BlockPlacement.resolve(user, Material.OAK_SLAB, TARGET, Direction.UP, 1);
    assertEquals(TARGET, merged.position);
    assertEquals(SlabType.DOUBLE, merged.state.property(SLAB_TYPE));
    assertFalse(merged.state.property(WATERLOGGED));
    var below = BlockPlacement.resolve(user, Material.OAK_SLAB, TARGET, Direction.DOWN, 0);
    assertEquals(TARGET.down(), below.position);
    assertEquals(SlabType.TOP, below.state.property(SLAB_TYPE));
  }
}

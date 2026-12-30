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
import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.world.PacketTerrain;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.block.state.property.BlockStateProperties.HORIZONTAL_FACING;
import static de.jpx3.intave.block.state.property.BlockStateProperties.WATERLOGGED;
import static de.jpx3.intave.version.ProtocolVersions.*;
import static org.junit.jupiter.api.Assertions.*;

final class LadderPlacementTest {
  private static final BlockPosition TARGET = new BlockPosition(4, 64, 4);

  @BeforeEach
  void setupVersion() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_4_1);
  }

  @Test
  void frontOfLadderRejectsAnotherLadderEvenWithASideWall() {
    for (int protocol : new int[]{VER_1_13_2, VER_1_21_4, VER_26_4_1}) {
      var user = PacketTerrain.client(protocol);
      var ladder = Blocks.forProtocol(protocol).get(Material.LADDER).defaultBlockState();
      PacketTerrain.put(user, TARGET.south(), Material.STONE);
      PacketTerrain.put(user, TARGET, ladder.withProperty(HORIZONTAL_FACING, Direction.NORTH));
      PacketTerrain.put(user, TARGET.north().west(), Material.STONE);
      assertNull(BlockPlacement.resolve(user, Material.LADDER, TARGET, Direction.NORTH, 0.5F));
    }
  }

  @Test
  void fallingPastALadderOnlyCollidesWithASupportedPlacement() {
    var user = PacketTerrain.client(VER_26_4_1);
    PacketTerrain.put(user, TARGET.south(), Material.STONE);
    var before = BoundingBox.fromBounds(4.2, 65.1, 3.35, 4.8, 66.9, 3.95);
    var after = before.offset(0, -0.3, 0);
    for (boolean supported : new boolean[]{true, false}) {
      PacketTerrain.put(user, TARGET, supported ? Material.STONE : Material.LADDER);
      var placement = BlockPlacement.resolve(user, Material.LADDER, TARGET, Direction.NORTH, 0.5F);
      if (placement != null) {
        assertTrue(user.world().predictBlockState(placement.position, placement.state, 1));
      }
      assertFalse(Collision.present(user, user.meta().movement(), before));
      assertEquals(supported, Collision.present(user, user.meta().movement(), after));
      user.world().acknowledgeBlockPredictions(user.world().epoch(), 1);
    }
  }

  @Test
  void floorAndPartialSideDoNotSupportALadder() {
    var user = PacketTerrain.client(VER_26_4_1);
    PacketTerrain.put(user, TARGET, Material.STONE);
    assertNull(BlockPlacement.resolve(user, Material.LADDER, TARGET, Direction.UP, 1));
    PacketTerrain.put(user, TARGET.up().east(), Material.OAK_SLAB);
    assertNull(BlockPlacement.resolve(user, Material.LADDER, TARGET, Direction.UP, 1));
  }

  @Test
  void floorClickFindsTheAvailableWallAndKeepsSourceWater() {
    var user = PacketTerrain.client(VER_26_4_1);
    user.meta().movement().rotationYaw = 0;
    PacketTerrain.put(user, TARGET, Material.STONE);
    PacketTerrain.put(user, TARGET.up(), Material.WATER);
    PacketTerrain.put(user, TARGET.up().east(), Material.STONE);
    var ladder = BlockPlacement.resolve(user, Material.LADDER, TARGET, Direction.UP, 1);
    assertEquals(TARGET.up(), ladder.position);
    assertEquals(Direction.WEST, ladder.state.property(HORIZONTAL_FACING));
    assertTrue(ladder.state.property(WATERLOGGED));
  }

  @Test
  void floorClickUsesTheNearestSupportedDirection() {
    for (int protocol : new int[]{VER_1_16, VER_1_21_11, VER_26_4_1}) {
      var user = PacketTerrain.client(protocol);
      PacketTerrain.put(user, TARGET, Material.STONE);
      PacketTerrain.put(user, TARGET.up().south(), Material.STONE);
      PacketTerrain.put(user, TARGET.up().east(), Material.STONE);
      user.meta().movement().setRotation(-30, 75);
      var south = BlockPlacement.resolve(user, Material.LADDER, TARGET, Direction.UP, 1);
      assertEquals(Direction.NORTH, south.state.property(HORIZONTAL_FACING));
      user.meta().movement().setRotation(-60, 75);
      var east = BlockPlacement.resolve(user, Material.LADDER, TARGET, Direction.UP, 1);
      assertEquals(Direction.WEST, east.state.property(HORIZONTAL_FACING));
    }
  }

  @Test
  void stairSupportsALadderOnlyOnItsFullBack() {
    var user = PacketTerrain.client(VER_26_4_1);
    var stairs = Blocks.forProtocol(user.protocolVersion()).get(Material.OAK_STAIRS).defaultBlockState();
    PacketTerrain.put(user, TARGET, stairs.withProperty(HORIZONTAL_FACING, Direction.NORTH));
    assertNotNull(BlockPlacement.resolve(user, Material.LADDER, TARGET, Direction.NORTH, 0.5F));
    assertNull(BlockPlacement.resolve(user, Material.LADDER, TARGET, Direction.SOUTH, 0.25F));
  }

  @Test
  void supportAndCollisionDifferForLeavesAndShortBlocks() {
    var user = PacketTerrain.client(VER_26_4_1);
    PacketTerrain.put(user, TARGET, Material.OAK_LEAVES);
    assertNull(BlockPlacement.resolve(user, Material.LADDER, TARGET, Direction.WEST, 0.5F));
    for (Material support : new Material[]{Material.HONEY_BLOCK, Material.SOUL_SAND, Material.MUD}) {
      PacketTerrain.put(user, TARGET, support);
      assertNotNull(BlockPlacement.resolve(user, Material.LADDER, TARGET, Direction.WEST, 0.5F));
    }
  }

  @Test
  void clickedWallTakesPrecedenceOverViewDirection() {
    for (int protocol : new int[]{VER_1_12, VER_1_13_2, VER_26_4_1}) {
      var user = PacketTerrain.client(protocol);
      user.meta().movement().rotationYaw = 90;
      PacketTerrain.put(user, TARGET, Material.STONE);
      PacketTerrain.put(user, TARGET.north().west(), Material.STONE);
      var ladder = BlockPlacement.resolve(user, Material.LADDER, TARGET, Direction.NORTH, 0.5F);
      assertEquals(TARGET.north(), ladder.position);
      assertEquals(Direction.NORTH, ladder.state.property(HORIZONTAL_FACING));
    }
  }
}

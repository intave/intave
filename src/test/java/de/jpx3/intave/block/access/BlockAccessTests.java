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

import de.jpx3.intave.block.Block;
import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.ClientChunkState;
import de.jpx3.intave.world.PacketTerrain;
import de.jpx3.intave.world.World;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

final class BlockAccessTests {
  @TestFactory
  Stream<DynamicTest> terrainFollowsConfirmedPackets() {
    return PacketTerrain.forEachVersion(protocol -> {
      BlockRegistry registry = Blocks.forProtocol(protocol);
      User user = PacketTerrain.client(protocol);
      World terrain = user.blocks();
      Runnable load = PacketTerrain.pendingChunk(user, -1, 0);
      assertEquals(ClientChunkState.PENDING, terrain.chunkLoadState(-1, 0));
      assertFalse(terrain.isChunkLoaded(-1, 0));
      load.run();
      assertTrue(terrain.isChunkLoaded(-1, 0));
      BlockPosition position = new BlockPosition(-1, 64, 3);
      int id = registry.defaultStateId(Material.STONE);
      PacketTerrain.put(user, position, Material.STONE);
      assertSame(registry.stateById(id), user.blocks().stateAt(position));
      assertEquals(Material.STONE, user.blocks().typeAt(position));
      assertTrue(user.blocks().collisionShapeAt(position).isCubic());
      assertTrue(user.world().predictBlockState(position, Blocks.AIR.defaultBlockState(), 1));
      assertTrue(terrain.hasSequencedPrediction(-1, 64, 3));
      assertTrue(terrain.knownStateAt(position).isAir());
      assertTrue(terrain.sectionViewAt(-1, 4, 0).stateAt(15, 0, 3).isAir());
      assertEquals(id, user.world().confirmedBlockStateIdAt(-1, 64, 3));
      user.world().acknowledgeBlockPredictions(user.world().epoch(), 1);
      assertFalse(terrain.hasPrediction(-1, 64, 3));
      assertSame(registry.stateById(id), terrain.knownStateAt(position));
      user.world().unloadChunk(-1, 0);
      assertFalse(terrain.isChunkLoaded(-1, 0));
      assertNull(terrain.knownStateAt(position));
      assertTrue(user.blocks().collisionShapeAt(position).isEmpty());
    });
  }

  @TestFactory
  Stream<DynamicTest> replacementUsesTheClickedState() {
    return PacketTerrain.forEachVersion(protocol -> {
      BlockRegistry registry = Blocks.forProtocol(protocol);
      Block stone = registry.get(Material.STONE);
      Block fern = registry.get(Material.FERN);
      assertTrue(fern.canReplace(fern.defaultBlockState(), stone, Direction.UP, 1));
      assertFalse(fern.canReplace(fern.defaultBlockState(), fern, Direction.UP, 1));
      assertFalse(stone.canReplace(stone.defaultBlockState(), fern, Direction.UP, 1));
    });
  }
}

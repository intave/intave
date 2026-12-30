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

package de.jpx3.intave.block.interact;

import de.jpx3.intave.block.Block;
import de.jpx3.intave.block.BlockRegistry;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BlockUpdate;
import de.jpx3.intave.share.DoubleBlockHalf;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.PacketTerrain;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.stream.Stream;

import static de.jpx3.intave.block.state.property.BlockStateProperties.DOUBLE_BLOCK_HALF;
import static de.jpx3.intave.block.state.property.BlockStateProperties.OPEN;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_13;
import static org.junit.jupiter.api.Assertions.*;

final class BlockInteractionTests {
  @TestFactory
  Stream<DynamicTest> handInteractionPreservesOtherProperties() {
    return PacketTerrain.forEachVersion(protocol -> {
      BlockRegistry registry = Blocks.forProtocol(protocol);
      User user = PacketTerrain.client(protocol);
      PacketTerrain.pendingChunk(user, 0, 0).run();
      BlockPosition position = new BlockPosition(4, 64, 4);
      for (Material type : Material.blocks()) {
        if (!type.name().endsWith("_TRAPDOOR") && !type.name().endsWith("_FENCE_GATE")) {
          continue;
        }
        Block block = registry.get(type);
        if (block == null) {
          continue;
        }
        for (BlockState state : block.states()) {
          user.world().predictBlockState(position, state, -1);
          block.interact(user, state, position, -1);
          BlockState result = user.world().stateAt(position);
          if (type == Material.IRON_TRAPDOOR) {
            assertSame(state, result);
          } else {
            assertEquals(!state.property(OPEN), result.property(OPEN));
            block.interact(user, result, position, -1);
            assertEquals(state.property(OPEN), user.world().stateAt(position).property(OPEN));
          }
        }
      }
    });
  }

  @TestFactory
  Stream<DynamicTest> doorHalvesFollowClientProtocol() {
    return PacketTerrain.forEachVersion(protocol -> {
      BlockRegistry registry = Blocks.forProtocol(protocol);
      User user = PacketTerrain.client(protocol);
      PacketTerrain.pendingChunk(user, 0, 0).run();
      BlockPosition position = new BlockPosition(4, 64, 4);
      for (Material type : List.of(Material.OAK_DOOR, Material.IRON_DOOR)) {
        Block block = registry.get(type);
        BlockState lower = block.defaultBlockState();
        BlockState upper = lower.withProperty(DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER);
        user.world().stageBlockUpdates(List.of(
          new BlockUpdate(position, registry.stateId(lower)), new BlockUpdate(position.above(), registry.stateId(upper))
        )).run();
        block.interact(user, upper, position.above(), 1);
        assertEquals(type != Material.IRON_DOOR, user.world().stateAt(position).property(OPEN));
        assertEquals(type != Material.IRON_DOOR && protocol >= VER_1_13, user.world().stateAt(position.above()).property(OPEN));
        user.world().acknowledgeBlockPredictions(user.world().epoch(), 1);
        assertSame(lower, user.world().stateAt(position));
        assertSame(upper, user.world().stateAt(position.above()));
      }
    });
  }
}

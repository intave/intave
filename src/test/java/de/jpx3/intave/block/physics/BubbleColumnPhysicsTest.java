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

package de.jpx3.intave.block.physics;

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.state.property.BlockStateProperties;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.movement.environment.MockSimulationEnvironment;
import de.jpx3.intave.check.movement.environment.SimulationEnvironment;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BlockUpdate;
import de.jpx3.intave.share.ChunkColumnData;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import org.junit.jupiter.api.Test;

import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_4;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_5;
import static org.junit.jupiter.api.Assertions.*;

final class BubbleColumnPhysicsTest {
  @Test
  void legacyClientOnlyTreatsAirAsAnOpenSurface() {
    assertEquals(0.1D, rise(VER_1_21_4, Material.AIR));
    assertEquals(0.06D, rise(VER_1_21_4, Material.TORCH));
  }

  @Test
  void modernClientRequiresAnEmptyCollisionShapeAndDryFluid() {
    assertEquals(0.1D, rise(VER_1_21_5, Material.TORCH));
    assertEquals(0.06D, rise(VER_1_21_5, Material.WATER));
    assertEquals(0.06D, rise(VER_1_21_5, Material.STONE));
  }

  private static double rise(int protocol, Material above) {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_21_5);
    User user = UserFactory.createFallback();
    user.meta().protocol().setProtocolVersion(protocol);
    var registry = Blocks.forProtocol(protocol);
    user.world().stageChunkUpdate(0, 0, registry, ChunkColumnData.EMPTY, true).run();
    var position = new BlockPosition(0, 64, 0);
    user.world().stageBlockUpdates(java.util.List.of(new BlockUpdate(position.above(), registry.defaultStateId(above)))).run();
    var state = registry.get(Material.BUBBLE_COLUMN).defaultBlockState().withProperty(BlockStateProperties.DRAG, false);
    MockSimulationEnvironment root = new MockSimulationEnvironment(user);
    root.addFallDistance(4.0D);
    SimulationEnvironment candidate = root.mutableView();
    Motion result = state.block().entityInside(state, user.world(), position, candidate,
      Position.of(0, 64, 0), new Motion(0.1D, 0.0D, -0.2D), true);
    assertEquals(4.0D, root.fallDistance());
    assertEquals(result.motionY() == 0.06D ? 0.0D : 4.0D, candidate.fallDistance());
    candidate.commitTo(root);
    assertEquals(result.motionY() == 0.06D ? 0.0D : 4.0D, root.fallDistance());
    return result.motionY();
  }
}

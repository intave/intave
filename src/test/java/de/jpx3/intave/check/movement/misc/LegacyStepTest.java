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

package de.jpx3.intave.check.movement.misc;

import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.block.view.BlockView;
import de.jpx3.intave.check.movement.environment.MockSimulationEnvironment;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.player.collider.complex.SimulationResult;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class LegacyStepTest {
  @Test
  void oneSevenStepsHalfABlockButDoesNotTryTheExpandedPathUnderACeiling() {
    assertEquals(0.5D, walk(5, 0.5D, false).offsetMotion().motionY());
    assertFalse(walk(5, 0.5625D, false).step());
    assertTrue(walk(47, 0.5625D, false).step());
    assertFalse(walk(5, 0.25D, true).step());
    assertEquals(0.25D, walk(47, 0.25D, true).offsetMotion().motionY());
  }

  private static SimulationResult walk(int protocol, double height, boolean ceiling) {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    World world = FakeWorldFactory.createWorld(0, 256);
    Location start = new Location(world, 0.625, 64, 0.5);
    Player player = FakePlayerFactory.createPlayer((method, args) -> switch (method) {
      case "getWorld" -> world;
      case "getLocation" -> start.clone();
      default -> null;
    });
    BlockView cache = new BlockView() {
      private boolean solid(int x, int y, int z) {
        return x >= 0 && x <= 1 && z == 0 && (y == 63 || x == 1 && (y == 64 || ceiling && y == 66));
      }

      @Override
      public BlockState stateAt(int x, int y, int z) {
        return solid(x, y, z) ? Blocks.get(Material.STONE).defaultBlockState() : Blocks.AIR.defaultBlockState();
      }

      @Override
      public BlockShape collisionShapeAt(int x, int y, int z) {
        if (!solid(x, y, z)) {
          return BlockShapes.emptyShape();
        }
        double bottom = y == 66 ? 0.125D : 0;
        double top = y == 64 ? height : 1;
        return BoundingBox.fromBounds(x, y + bottom, z, x + 1, y + top, z + 1);
      }
    };
    User user = UserFactory.createTestUserFor(player, (u, key) -> switch (key) {
      case "blocks" -> cache;
      case "protocolVersion" -> protocol;
      default -> null;
    });
    MockSimulationEnvironment environment = new MockSimulationEnvironment(user);
    environment.setBoundingBox(BoundingBox.fromBounds(0.325, 64, 0.2, 0.925, 65.8, 0.8));
    environment.setStepHeight(Simulators.PLAYER.stepHeight(user));
    environment.setOnGround(true);
    return user.collider().collide(user, environment, new Motion(0.25, -0.08, 0), 0.625, 64, 0.5, false);
  }
}

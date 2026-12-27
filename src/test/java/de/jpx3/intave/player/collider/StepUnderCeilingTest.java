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

package de.jpx3.intave.player.collider;

import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.block.cache.MockFullBlockStaticPlane;
import de.jpx3.intave.player.collider.complex.SimulationResult;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.meta.MovementMetadata;
import org.bukkit.World;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A step up needs room for the whole body, also above the place where the body is now. */
final class StepUnderCeilingTest {
  private static final Position START = Position.of(0.5D, 50.0D, 0.5D);

  @Test
  void aBlockAboveTheStepKeepsTheBodyDown() {
    for (int protocol : new int[]{47, 107, 340, 477, 754, 763, 766, 767, 777}) {
      String client = "Protocol " + protocol;
      assertEquals(1.0D, stepAt(protocol, false).motionY(), 1.0E-6D, client);
      Motion blocked = stepAt(protocol, true);
      assertEquals(0.0D, blocked.motionY(), 1.0E-6D, client);
      assertEquals(0.2D, blocked.motionX(), 1.0E-6D, client);
    }
  }

  private static Motion stepAt(int protocol, boolean ceiling) {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_21_4);
    MockFullBlockStaticPlane blocks = MockFullBlockStaticPlane.createWithHorizontalPlaneAt(49);
    World world = FakeWorldFactory.createWorld((name, args) -> name.startsWith("isChunk") ? true : null);
    blocks.setStone(1, 50, 0);
    if (ceiling) {
      blocks.setStone(1, 52, 0);
    }
    User user = userIn(world, protocol, blocks);
    MovementMetadata movement = user.meta().movement();
    movement.updateMovement(START, Rotation.zero());
    movement.setLastPosition(START);
    movement.onGround = true;
    movement.setLastOnGround(true);
    movement.setStepHeight(1.0F);
    SimulationResult result = Colliders.collision(
      user, movement.mutableView(), new Motion(0.4D, -0.0784D, 0.0D), false, START.getX(), START.getY(), START.getZ()
    );
    return result.offsetMotion();
  }

  private static User userIn(World world, int protocol, MockFullBlockStaticPlane blocks) {
    UUID id = UUID.randomUUID();
    return UserFactory.createTestUserFor(
      FakePlayerFactory.createPlayer((name, args) -> {
        switch (name) {
          case "getWorld": return world;
          case "getLocation": return START.toLocation(world);
          case "getUniqueId": return id;
          default: return null;
        }
      }),
      (ignored, key) -> {
        switch (key) {
          case "blockCache": return blocks;
          case "protocolVersion": return protocol;
          default: return null;
        }
      }
    );
  }
}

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

import de.jpx3.intave.block.PowderSnowBlock;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.block.view.PlaybackBlockView;
import de.jpx3.intave.check.movement.environment.MockSimulationEnvironment;
import de.jpx3.intave.item.EquipmentSlot;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.test.record.BlockStateKey;
import de.jpx3.intave.module.test.record.MovementRecording;
import de.jpx3.intave.share.Axis;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_4;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_5;
import static org.junit.jupiter.api.Assertions.*;

final class PowderSnowPhysicsTest {
  private static final BlockPosition POWDER_POSITION = BlockPosition.of(10, 20, 30);

  @BeforeEach
  void setUp() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_21_4);
  }

  @Test
  void onlyBootsEquippedOnTheFeetAllowWalkingOnPowderSnow() {
    User user = userWithPowderSnow(VER_1_21_4);
    var inventory = user.meta().inventory();
    var boots = new ItemStack(MinecraftKey.withDefaultNamespace("leather_boots"), 1, VER_1_21_4);
    inventory.setHeldItemSlot(3);
    inventory.playerInventory().restoreContents(Map.of(3, boots));
    assertTrue(inventory.hasEquipped(EquipmentSlot.MAIN_HAND, boots.type()));
    Runnable equip = inventory.playerInventory().update(VER_1_21_4, 0, false, Map.of(8, boots), false, null);
    assertFalse(PowderSnowBlock.canWalkOnPowderSnow(user));
    equip.run();
    inventory.setHeldItemSlot(0);
    assertFalse(inventory.hasEquipped(EquipmentSlot.MAIN_HAND, boots.type()));
    assertTrue(PowderSnowBlock.canWalkOnPowderSnow(user));
  }

  @Test
  void entityInsideReadsTheCandidateEnvironmentPosition() {
    User user = userWithPowderSnow(VER_1_21_4);
    user.meta().movement().positionX = 0.5D;
    user.meta().movement().positionY = 0.0D;
    user.meta().movement().positionZ = 0.5D;
    MockSimulationEnvironment candidate = new MockSimulationEnvironment(user);
    candidate.setPosition(10.5D, 20.0D, 30.5D);

    var state = user.blocks().stateAt(POWDER_POSITION);
    state.block().entityInside(
      state, user.blocks(), POWDER_POSITION, candidate,
      Position.of(10.5D, 20.0D, 30.5D), Motion.newEmpty(), true
    );

    assertEquals(new Motion(0.9F, 1.5F, 0.9F), candidate.motionMultiplier().toMotion());
  }

  @Test
  void entityInsideShapeBecomesContextualFrom1215() {
    User user = userWithPowderSnow(VER_1_21_5);
    MockSimulationEnvironment candidate = new MockSimulationEnvironment(user);
    candidate.addFallDistance(3.0D);
    var state = user.blocks().stateAt(POWDER_POSITION);

    BlockShape shape = state.block().entityInsideCollisionShape(state, user.blocks(), POWDER_POSITION, candidate);

    assertFalse(shape.isCubic());
    assertEquals(0.9D, shape.max(Axis.Y_AXIS), 0.000001D);
  }

  @Test
  void legacyEntityInsideShapeRemainsAFullCube() {
    User user = userWithPowderSnow(VER_1_21_4);
    MockSimulationEnvironment candidate = new MockSimulationEnvironment(user);
    candidate.addFallDistance(3.0D);
    var state = user.blocks().stateAt(POWDER_POSITION);

    assertTrue(state.block().entityInsideCollisionShape(state, user.blocks(), POWDER_POSITION, candidate).isCubic());
  }

  private static User userWithPowderSnow(int protocolVersion) {
    MovementRecording recording = MovementRecording.create();
    PlaybackBlockView blockView = new PlaybackBlockView(recording);
    blockView.updateBlocks(Map.of(
      POWDER_POSITION, BlockStateKey.of(Material.POWDER_SNOW, 0)
    ));
    World world = FakeWorldFactory.createWorld(
      (methodName, arguments) -> "isChunkLoaded".equals(methodName) ? true : null
    );
    UUID playerId = UUID.randomUUID();
    Player player = FakePlayerFactory.createPlayer(
      (methodName, arguments) -> {
        switch (methodName) {
          case "getWorld":
            return world;
          case "getLocation":
            return new Location(world, 0.5D, 0.0D, 0.5D);
          case "getUniqueId":
            return playerId;
          default:
            return null;
        }
      }
    );
    return UserFactory.createTestUserFor(player, (user, key) -> {
      switch (key) {
        case "blocks":
          return blockView;
        case "protocolVersion":
          return protocolVersion;
        default:
          return null;
      }
    });
  }
}

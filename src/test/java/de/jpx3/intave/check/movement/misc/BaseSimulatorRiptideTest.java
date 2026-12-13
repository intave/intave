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

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.block.cache.MockFullBlockStaticPlane;
import de.jpx3.intave.block.physics.BlockPhysics;
import de.jpx3.intave.check.movement.config.MovementConfiguration;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.player.collider.complex.SimulationResult;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.MovementMetadata;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static de.jpx3.intave.check.movement.environment.MoveMetric.RIPTIDE_SPIN;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_21_11;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_26_2;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_26_3;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class BaseSimulatorRiptideTest {
  private static final double LIFT = (double) 1.1999999F;
  private static final double LAUNCH = 3.0D - 0.08D * 0.98F;

  @AfterEach
  void resetVersion() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER1_21_4);
    BlockPhysics.setup(MinecraftVersions.VER1_21_4);
  }

  @Test
  void verticalLaunchOn1_21_11() {
    verifyVerticalLaunch(VER_1_21_11);
  }

  @Test
  void verticalLaunchOn26_2() {
    verifyVerticalLaunch(VER_26_2);
  }

  @Test
  void verticalLaunchOn26_3() {
    verifyVerticalLaunch(VER_26_3);
  }

  private void verifyVerticalLaunch(int protocol) {
    Motion after = simulate(protocol, 1, 3, LIFT + LAUNCH, true, false);
    assertEquals((LAUNCH - 0.08D) * 0.98F, after.motionY, 1.0E-8);
    assertEquals(0.0, after.motionX);
    assertEquals(0.0, after.motionZ);
  }

  @Test
  void diagonalGroundLaunchAlsoPreservesMomentum() {
    double launch = Math.sqrt(4.5D) - 0.08D * 0.98F;
    assertEquals((launch - 0.08D) * 0.98F,
      simulate(VER_1_21_11, 1, 3, LIFT + launch, true, false).motionY, 1.0E-8);
  }

  @Test
  void staleUnenchantedAndExcessiveMotionDoNotReceiveTheCorrection() {
    assertEquals(-0.08D * 0.98F, simulate(VER_1_21_11, 2, 3, LIFT + LAUNCH, true, false).motionY);
    assertEquals(-0.08D * 0.98F, simulate(VER_1_21_11, 1, 0, LIFT + LAUNCH, true, false).motionY);
    assertEquals(-0.08D * 0.98F, simulate(VER_1_21_11, 1, 3, 20.0D, true, false).motionY);
  }

  @Test
  void ceilingCollisionAndWebStillClearVelocity() {
    assertEquals(-0.08D * 0.98F, simulate(VER_1_21_11, 1, 3, 0.4D, false, false).motionY);
    assertEquals(-0.08D * 0.98F, simulate(VER_1_21_11, 1, 3, LIFT + LAUNCH, true, true).motionY);
  }

  private Motion simulate(int protocol, int tick, int level, double receivedY, boolean floor, boolean web) {
    MinecraftVersion version = protocol == VER_26_2 ? MinecraftVersions.VER26_2
      : protocol == VER_26_3 ? MinecraftVersions.VER26_3 : new MinecraftVersion("1.21.11");
    MinecraftVersion.setCurrent(version);
    BlockPhysics.setup(version);
    Position position = Position.of(0.5, 80.0 + receivedY, 0.5);
    World world = FakeWorldFactory.createWorld((name, args) -> switch (name) {
      case "isChunkLoaded", "isChunkInUse", "hasStorm" -> true;
      default -> null;
    });
    UUID id = UUID.randomUUID();
    Player player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "getWorld" -> world;
      case "getLocation" -> new Location(world, position.getX(), position.getY(), position.getZ());
      case "getUniqueId" -> id;
      default -> null;
    });
    User user = UserFactory.createTestUserFor(player, (ignored, key) -> switch (key) {
      case "blockCache" -> MockFullBlockStaticPlane.createWithHorizontalPlaneAt(79);
      case "protocolVersion" -> protocol;
      default -> null;
    });
    UserRepository.manuallyRegisterUser(player, user);
    try {
      MovementMetadata env = user.meta().movement();
      env.updateMovement(position, Rotation.zero());
      env.setVerifiedLastPosition(Position.of(0.5, 80, 0.5), "riptide launch regression");
      env.setLastPosition(Position.of(0.5, 80, 0.5));
      env.setLastOnGround(true);
      env.onGround = floor;
      env.collidedVertically = true;
      env.onGroundWithRiptide = true;
      env.highestLocalRiptideLevel = level;
      env.activeTick(RIPTIDE_SPIN);
      for (int i = 0; i < tick; i++) {
        env.inactiveTick(RIPTIDE_SPIN);
      }
      Motion prediction = new Motion(0, floor ? -0.0784 : 3.0, 0);
      env.setSimulationResult(new SimulationResult(prediction, Motion.newEmpty(), prediction.copy(), floor,
        false, true, false, false, false, false, 0));
      env.setBaseMotion(prediction);
      env.setFrictionMaterial(Material.STONE);
      env.setCollideMaterial(Material.STONE);
      env.setInWater(false);
      env.setInLava(false);
      env.setInWeb(web);
      return Simulators.PLAYER.simulateAfterTick(user, env.mutableView(), MovementConfiguration.blank(),
        position, new Motion(0, receivedY, 0));
    } finally {
      UserRepository.unregisterUser(player);
    }
  }
}

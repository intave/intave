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

package de.jpx3.intave.check.movement.branch;

import de.jpx3.intave.check.movement.environment.MockSimulationEnvironment;
import de.jpx3.intave.check.movement.environment.MoveMetric;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ProtocolVersions;
import org.bukkit.Location;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SprintingBrancherTest {
  @BeforeAll
  static void setUpVersion() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
  }

  @Test
  void rejectsSprintingWhenNotMovingForward() {
    for (int protocol : new int[]{ProtocolVersions.VER_1_8, ProtocolVersions.VER_1_21_4}) {
      User user = user(protocol);
      MockSimulationEnvironment environment = environment(user);
      environment.setSprinting(true);
      for (int i = 0; i < 5; i++) {
        environment.inactiveTick(MoveMetric.SPRINT_CHANGE);
      }

      assertFalse(allowsSprint(user, environment, 0, 1), "pure strafe on " + protocol);
      assertFalse(allowsSprint(user, environment, -1, 0), "backward on " + protocol);
      assertFalse(allowsSprint(user, environment, -1, 1), "backward diagonal on " + protocol);
      assertTrue(allowsSprint(user, environment, 1, 0), "forward on " + protocol);
      assertTrue(allowsSprint(user, environment, 1, -1), "forward diagonal on " + protocol);
    }
  }

  @Test
  void swimSprintCanContinueWithoutForwardInputOnTheBottomOrWhileDescending() {
    for (int protocol : new int[]{ProtocolVersions.VER_1_21_4, ProtocolVersions.VER_1_21_5}) {
      User user = user(protocol);
      MockSimulationEnvironment environment = environment(user);
      environment.setSprinting(true);
      environment.setLastSprinting(true);
      environment.setSwimming(true);
      environment.setInWater(true);
      environment.setLastOnGround(true);
      assertTrue(allowsSprint(user, environment, 0, 1), "on bottom " + protocol);

      environment.setLastOnGround(false);
      assertFalse(allowsSprint(user, environment, 0, 1), "midwater " + protocol);
      environment.setSneaking(true);
      assertTrue(allowsSprint(user, environment, 0, 1), "descending " + protocol);

      environment.setInWater(false);
      assertFalse(allowsSprint(user, environment, 0, 1), "left water " + protocol);
      environment.setInWater(true);
      environment.setSwimming(false);
      assertFalse(allowsSprint(user, environment, 0, 1), "wading " + protocol);
    }
  }

  @Test
  void swimSprintAtLowFoodRespectsTheClientVersion() {
    for (int protocol : new int[]{ProtocolVersions.VER_1_21_4, ProtocolVersions.VER_1_21_5}) {
      User user = user(protocol);
      user.meta().abilities().setAllowFlying(false);
      user.meta().abilities().foodLevel = 6;
      MockSimulationEnvironment environment = environment(user);
      environment.setSprinting(true);
      environment.setLastSprinting(true);
      environment.setSwimming(true);
      environment.setInWater(true);
      environment.setLastOnGround(true);
      assertEquals(protocol == ProtocolVersions.VER_1_21_4, allowsSprint(user, environment, 0, 0));
      environment.setLastOnGround(false);
      assertFalse(allowsSprint(user, environment, 1, 0), "low food in midwater " + protocol);
    }
  }

  @Test
  void rejectsStarvingSprintIncludingFoodLevelSixAndLegacyAlwaysSelector() {
    for (int protocol : new int[]{ProtocolVersions.VER_1_8, ProtocolVersions.VER_1_21_4}) {
      User user = user(protocol);
      user.meta().abilities().setAllowFlying(false);
      MockSimulationEnvironment environment = environment(user);
      environment.setSprinting(true);
      for (int i = 0; i < 5; i++) {
        environment.inactiveTick(MoveMetric.SPRINT_CHANGE);
      }

      user.meta().abilities().foodLevel = 0;
      assertFalse(allowsSprint(user, environment, 1, 0), "food 0 on " + protocol);

      user.meta().abilities().foodLevel = 6;
      assertFalse(allowsSprint(user, environment, 1, 0), "food 6 on " + protocol);

      user.meta().abilities().foodLevel = 7;
      assertTrue(allowsSprint(user, environment, 1, 0), "food 7 on " + protocol);
    }
  }

  @Test
  void allowsSprintingAtLowFoodWhenFlightIsAllowed() {
    User user = user(ProtocolVersions.VER_1_21_4);
    user.meta().abilities().setAllowFlying(true);
    user.meta().abilities().foodLevel = 0;
    MockSimulationEnvironment environment = environment(user);
    environment.setSprinting(true);

    assertTrue(allowsSprint(user, environment, 1, 0));
  }

  private static boolean allowsSprint(
    User user,
    MockSimulationEnvironment environment,
    int forward,
    int strafe
  ) {
    MovementSearchInput input = MovementSearchInput.forTick(
      user, Simulators.PLAYER, environment, false
    );
    MovementSearchBranch seed = MovementSearchBranch.blank(input)
      .withKeypress(forward, strafe);
    List<MovementSearchBranch> output = new ArrayList<>();
    new SprintingBrancher().branch(input, seed, output);
    return output.stream().anyMatch(MovementSearchBranch::isSprinting);
  }

  private static User user(int protocol) {
    User user = UserFactory.createTestUserFor(
      FakePlayerFactory.createPlayer((methodName, arguments) ->
        methodName.equals("getLocation")
          ? new Location(null, 0.0D, 64.0D, 0.0D)
          : null
      ),
      protocol
    );
    UserRepository.manuallyRegisterUser(user.player(), user);
    user.meta().abilities().foodLevel = 20;
    return user;
  }

  private static MockSimulationEnvironment environment(User user) {
    return new MockSimulationEnvironment(user);
  }
}

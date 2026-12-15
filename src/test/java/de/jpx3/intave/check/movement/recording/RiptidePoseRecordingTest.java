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

package de.jpx3.intave.check.movement.recording;

import de.jpx3.intave.block.cache.PlaybackBlockCacheView;
import de.jpx3.intave.block.collision.Collision;
import de.jpx3.intave.check.movement.config.MovementConfiguration;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.check.movement.simulator.Simulators;
import de.jpx3.intave.module.test.record.MovementRecording;
import de.jpx3.intave.module.test.record.action.ClientTickEndAction;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.user.UserRepository;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class RiptidePoseRecordingTest {
  // Missing server corrections limit this capture to individual poses. The underscore skips full replay.
  private static final String POSE_FIXTURE = "physics_test_runs/pose/riptide/_lily_pad_and_oak_leaves_26.3.ptr";

  @Test
  void leavingWaterDuringSpinSlowsOnlyOneInputAndFreshUseStartsAtZero() throws IOException {
    var transition = new ArrayList<Pose>();
    MovementRecordingPhysicsTests.processRecordingResource(
      "physics_test_runs/pose/riptide/charge_and_water_exit_26.3.ptr", (tick, simulation, actual) -> {
        var environment = simulation.environment();
        if (tick >= 305 && tick <= 307) {
          transition.add(environment.pose());
          assertEquals(tick == 305, environment.isSwimming());
          assertFalse(environment.inWater());
          assertTrue(environment.isAutoSpinAttack());
        }
        if (tick == 537) {
          var inventory = environment.user().meta().inventory();
          assertTrue(inventory.handActive());
          assertEquals(0, inventory.handActiveTicks);
        }
        if (tick == 99 || tick == 168 || tick == 546) assertNull(environment.riptideSpin());
        var predicted = simulation.offsetMotion();
        assertEquals(actual.motionX, predicted.motionX, 1.0E-7, "x at " + tick);
        assertEquals(actual.motionY, predicted.motionY, 1.0E-7, "y at " + tick);
        assertEquals(actual.motionZ, predicted.motionZ, 1.0E-7, "z at " + tick);
      }
    );
    assertEquals(List.of(Pose.SPIN_ATTACK, Pose.SWIMMING, Pose.SPIN_ATTACK), transition);
  }

  @Test
  void spinPassesUnderLilyPadAndLeaves() {
    checkPassage(66, -0.213478274, -0.577828565, 0.948910431);
  }

  @Test
  void spinPassesUnderLeavesWhileClimbingVines() {
    checkPassage(424, 0.118027458, -0.150000006, 0.129950074);
  }

  @Test
  void spinningAtTheSurfaceLetsThePlayerStartSwimming() {
    var recording = MovementRecording.loadFrom(Resources.resourceFromJarOrTestBuild(POSE_FIXTURE));
    var frames = recording.frames();
    var cache = new PlaybackBlockCacheView(recording);
    for (int i = 0; i <= 249; i++) cache.updateBlocks(frames.get(i).blocks());
    var position = frames.get(248).moveTo();
    var user = MovementRecordingPhysicsTests.createReplayUser(recording, cache, position);
    try {
      var movement = user.meta().movement();
      var rotation = frames.get(247).rotateTo();
      var input = frames.get(249).input();
      movement.setRotation(rotation.yaw(), rotation.pitch());
      movement.setOnGround(true);
      movement.setLastOnGround(true);
      movement.setLastSprinting(true);
      movement.lastSneaking = frames.get(248).input().sneakKey();
      movement.setSneaking(input.sneakKey());
      movement.setSimulator(Simulators.PLAYER);
      movement.setStepHeight(Simulators.PLAYER.stepHeight(user));
      var velocity = frames.get(247).moveTo().motionTo(position);
      velocity.multiply(0.9F);
      movement.setBaseMotion(velocity);
      var crouching = movement.mutableView();
      crouching.setPose(Pose.CROUCHING);
      // 26.3 publishes the eye-fluid sample from the previous move at the start of baseTick.
      crouching.updateEyesInWaterAfterMove();
      Simulators.PLAYER.simulatePreTick(user, velocity, crouching);
      assertFalse(crouching.areEyesInWater());
      assertFalse(crouching.isSwimming());

      movement.autoSpinAttack = true;
      movement.updatePose();
      assertEquals(Pose.SPIN_ATTACK, movement.pose());
      var branch = movement.mutableView();
      branch.updateEyesInWaterAfterMove();
      var initial = Simulators.PLAYER.simulatePreTick(user, velocity, branch);
      assertTrue(branch.areEyesInWater());
      assertTrue(branch.isSwimming());
      var keys = MovementConfiguration.blank().withKeypress(input.forward(), input.strafe())
        .withSprintingSetTo(true);
      var simulation = Simulators.PLAYER.simulateTick(user, initial, branch.immutableView(), keys);
      var expected = position.motionTo(frames.get(249).moveTo());
      var actual = simulation.offsetMotion();
      assertEquals(expected.motionX, actual.motionX, 1.0E-7);
      assertEquals(expected.motionY, actual.motionY, 1.0E-7);
      assertEquals(expected.motionZ, actual.motionZ, 1.0E-7);
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }

  // The recorder skipped both rejected moves. Reconstruct them from the last accepted
  // packet's velocity, input and rotation and check the actual map on both sides of the flag.
  private void checkPassage(int nextFrame, double dx, double dy, double dz) {
    var recording = MovementRecording.loadFrom(Resources.resourceFromJarOrTestBuild(POSE_FIXTURE));
    assertEquals(2, recording.actions().stream()
      .filter(action -> action instanceof ClientTickEndAction end && end.frameIndex() == nextFrame).count());
    var cache = new PlaybackBlockCacheView(recording);
    var frames = recording.frames();
    for (int i = 0; i < nextFrame; i++) cache.updateBlocks(frames.get(i).blocks());
    var last = frames.get(nextFrame - 1);
    var position = last.moveTo();
    var user = MovementRecordingPhysicsTests.createReplayUser(recording, cache, position);
    try {
      var movement = user.meta().movement();
      var velocity = frames.get(nextFrame - 2).moveTo().motionTo(position);
      velocity.motionX *= 0.91F;
      velocity.motionY = (velocity.motionY - 0.08D) * 0.98F;
      velocity.motionZ *= 0.91F;
      movement.setBaseMotion(velocity);
      movement.setRotation(last.rotateTo().yaw(), last.rotateTo().pitch());
      movement.setOnGround(false);
      movement.setLastOnGround(false);
      movement.setSimulator(Simulators.PLAYER);
      movement.setStepHeight(Simulators.PLAYER.stepHeight(user));
      var input = last.input();
      var keys = MovementConfiguration.blank().withKeypress(input.forward(), input.strafe())
        .withSprintingSetTo(input.sprintKey());

      movement.autoSpinAttack = true;
      movement.updatePose();
      assertEquals(Pose.SPIN_ATTACK, movement.pose());
      var branch = movement.mutableView();
      var initial = Simulators.PLAYER.simulatePreTick(user, velocity, branch);
      var simulation = Simulators.PLAYER.simulateTick(user, initial, branch.immutableView(), keys);
      var actual = simulation.offsetMotion();
      assertEquals(dx, actual.motionX, 1.0E-7);
      assertEquals(dy, actual.motionY, 1.0E-7);
      assertEquals(dz, actual.motionZ, 1.0E-7);
      assertFalse(simulation.result().collidedHorizontally());
      var destination = simulation.postTickPosition();
      var bounds = movement.boundingBox().offset(actual.motionX, actual.motionY, actual.motionZ);
      assertFalse(Collision.present(user, movement, bounds));
      assertTrue(Collision.present(user, movement, Pose.STANDING.boundingBoxOf(user, movement,
        destination.getX(), destination.getY(), destination.getZ())));

      movement.autoSpinAttack = false;
      movement.updatePose();
      assertEquals(Pose.STANDING, movement.pose());
      var standing = Simulators.PLAYER.simulateTick(user, initial, movement.immutableView(), keys);
      assertTrue(standing.result().collidedHorizontally());
    } finally {
      UserRepository.unregisterUser(user.player());
    }
  }
}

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

import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.block.tick.piston.PistonMovement;
import de.jpx3.intave.module.test.record.MovementRecording;
import de.jpx3.intave.module.test.record.action.Action;
import de.jpx3.intave.module.test.record.action.ClientTickEndAction;
import de.jpx3.intave.module.test.record.action.PistonAction;
import de.jpx3.intave.resource.Resources;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Direction;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class SidewaysPistonTest {
  private static final String DIRECTORY = "physics_test_runs/blocks/pistonslime/";

  @Test
  void westwardHeadDisplacesWithoutAddingVelocity() {
    var head = new PistonMovement(new BlockPosition(206, 62, 230), Direction.WEST, true, List.of());
    // Frame 12 is rotation-only. Frame 13 shows a second moving piston below the player.
    // Its exact vertical timing was not captured, so only assert the horizontal trajectory.
    var lift = new PistonMovement(new BlockPosition(204, 61, 230), Direction.UP, true, List.of());
    replay("sideways_west_with_lift.ptr", Map.of(
      12, List.of(new PistonAction(12, head)),
      13, List.of(new PistonAction(13, lift))
    ), 13, 14, false);
  }

  @Test
  void idleSlimeContactLaunchesBeforeTravelAndAirDragPrecedesGroundFriction() {
    var slime = new PistonMovement.MovedBlock(new BlockPosition(193, 62, 230),
      BlockShapes.originCube().elementaryBoxes(), true, false);
    var piston = new PistonMovement(new BlockPosition(192, 62, 230), Direction.EAST, true, List.of(slime));
    var pulled = new PistonMovement.MovedBlock(new BlockPosition(194, 62, 230),
      slime.boxes(), true, false);
    var retraction = new PistonMovement(piston.base(), Direction.EAST, false, List.of(pulled));
    replay("sideways_slime_east.ptr", Map.of(
      11, List.of(new PistonAction(11, piston), new ClientTickEndAction(11)),
      24, List.of(new PistonAction(24, retraction))
    ), 11, 16, true);
  }

  // Issue #165 predates tick-end recording. Supply the missing events in order,
  // keeping every captured position, block change and input as the oracle.
  private void replay(String file, Map<Integer, List<Action>> events, int first, int last, boolean checkY) {
    var recording = MovementRecording.loadFrom(Resources.resourceFromJarOrTestBuild(DIRECTORY + file));
    MovementRecordingPhysicsTests.preparePhysicsTestRuntime(recording);
    List<Action> actions = new ArrayList<>();
    for (int i = 1; i < recording.frames().size(); i++) {
      actions.add(new ClientTickEndAction(i));
      actions.addAll(events.getOrDefault(i, List.of()));
    }

    List<Integer> checked = new ArrayList<>();
    MovementRecordingPhysicsTests.processRecording(file, recording, actions, (frame, prediction, motion) -> {
      if (frame < first || frame > last) return;
      var expected = recording.frames().get(frame).moveTo();
      var predicted = prediction.predictedPosition();
      assertEquals(expected.getX(), predicted.getX(), 1.0E-7, "X at frame " + frame);
      assertEquals(expected.getZ(), predicted.getZ(), 1.0E-7, "Z at frame " + frame);
      if (checkY) assertEquals(expected.getY(), predicted.getY(), 1.0E-7, "Y at frame " + frame);
      checked.add(frame);
    });
    assertEquals(last - first + 1, checked.size());
  }
}

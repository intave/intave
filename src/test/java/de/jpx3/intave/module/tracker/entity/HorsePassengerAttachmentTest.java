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

package de.jpx3.intave.module.tracker.entity;

import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.share.Position;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class HorsePassengerAttachmentTest {
  @Test
  void vehicleMoveSamplesTheSameAnimationBeforeAndAfterTickEndPacketsWereIntroduced() {
    var beforeTickEnd = new HorsePassengerAttachment(767);
    var withTickEnd = new HorsePassengerAttachment(768);
    beforeTickEnd.updateMetadata(true, null, null);
    withTickEnd.updateMetadata(true, null, null);
    Position base = new Position();
    for (int tick = 0; tick < 8; tick++) {
      beforeTickEnd.tick(); // Rider look packet
      Position expected = beforeTickEnd.riderPosition(base, 90, Pose.STANDING, 1);
      assertEquals(expected, withTickEnd.riderPosition(base, 90, Pose.STANDING, 1));
      withTickEnd.tick(); // Client tick end, after vehicle move
    }
  }

  @Test
  void scalesTheHorseSeatAndPlayerAttachmentIndependently() {
    var horse = new HorsePassengerAttachment(777);
    horse.setScale(2);
    assertEquals(1.44375F * 2.0 - 0.6 * 0.5,
      horse.riderPosition(new Position(), 0, Pose.STANDING, 0.5F).getY(), 1e-8);
  }
}

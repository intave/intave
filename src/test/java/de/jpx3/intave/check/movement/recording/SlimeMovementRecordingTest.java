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

import de.jpx3.intave.module.test.record.MovementRecording;
import de.jpx3.intave.resource.Resources;
import org.junit.jupiter.api.Test;

import java.io.IOException;

final class SlimeMovementRecordingTest {
  @Test
  void modernAndLegacySlimeRecordingsRetainClientParity() throws IOException {
    for (String recording : new String[]{"slime_26.2.ptr", "slime_26.2_2.ptr", "slime_jumping_4_1_8_8.ptr"}) {
      String resource = "physics_test_runs/blocks/slime/" + recording;
      MovementRecording data = MovementRecording.loadFrom(Resources.resourceFromJarOrTestBuild(resource));
      System.out.println(recording + ": protocol=" + data.clientProtocolVersion() + ", server=" + data.serverVersion());
      MovementRecordingPhysicsTests.processRecordingResource(resource);
    }
  }
}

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

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

final class LegacyMovementRecordingReplayTest {
	@Test
	void replaysPositionlessFlyingPacketsBeforeSlimeJump() throws IOException {
		List<Integer> checked = new ArrayList<>();
		MovementRecordingPhysicsTests.processRecordingResource(
			"physics_test_runs/blocks/slime/slime_jumping_4_1_8_8.ptr", (tick, simulation, actual) -> {
				if (tick == 2) {
					assertFalse(simulation.configuration().anyKeypress());
					assertEquals(1, simulation.searchDepth());
					assertEquals(0.015905, simulation.offsetMotion().motionZ(), 1.0E-6);
					checked.add(tick);
				} else if (tick == 18 || tick == 19) {
					assertEquals(0.007472, simulation.offsetMotion().motionZ(), 1.0E-6);
					assertEquals(0.0, simulation.positionDifference(simulation.environment().position()), 1.0E-6);
					checked.add(tick);
				}
			}
		);
		assertEquals(List.of(2, 18, 19), checked);
	}
}

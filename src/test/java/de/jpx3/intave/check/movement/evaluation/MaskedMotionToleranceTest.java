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

package de.jpx3.intave.check.movement.evaluation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MaskedMotionToleranceTest {

	@Test
	public void testStupidity() {
		MaskedMotionTolerance tolerance = new MaskedMotionTolerance();
		tolerance.set(
			0.4707, 0.0
		);
		
		assertTrue(tolerance.isMotionXWithinLimit(
			0.4832
		));
	}

	@Test
	public void zeroTargetDoesNotGrantTolerance() {
		MaskedMotionTolerance tolerance = new MaskedMotionTolerance();
		assertFalse(tolerance.isMotionXWithinLimit(0.0));
		assertFalse(tolerance.isMotionXWithinLimit(-0.05));
		assertFalse(tolerance.isMotionXWithinLimit(0.02));
		assertFalse(tolerance.isMotionZWithinLimit(0.0));
		assertFalse(tolerance.isMotionZWithinLimit(-0.08));
		assertFalse(tolerance.isMotionZWithinLimit(0.02));
	}

	@Test
	public void negativeTargetMatchesNegativeRangeOnly() {
		MaskedMotionTolerance tolerance = new MaskedMotionTolerance();
		tolerance.set(-0.3, -0.2);
		assertTrue(tolerance.isMotionXWithinLimit(-0.35));
		assertTrue(tolerance.isMotionXWithinLimit(0.02));
		assertFalse(tolerance.isMotionXWithinLimit(0.1));
		assertFalse(tolerance.isMotionXWithinLimit(-0.5));
	}

}
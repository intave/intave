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

package de.jpx3.intave.world.border;

import de.jpx3.intave.share.Position;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

final class MovingWorldBorderTest {
	@Test
	void elapsedTimeSurvivesRecenterAndIdlePeriods() {
		AtomicLong time = new AtomicLong(100_000_000L);
		WorldBorder border = new MovingWorldBorder(Position.immutableEmpty(), 100, 20, 1000, 0, 100, time::get);
		assertEquals(50, border.shape().outline().maxX);
		time.addAndGet(500_000_000L);
		border.sampleTime();
		assertEquals(30, border.shape().outline().maxX);
		var halfway = border.shape();
		time.addAndGet(250_000_000L);
		assertSame(halfway, border.shape());
		border = border.withCenterAt(new Position(3, 0, 0)).withAbsoluteMaxSize(90);
		border.sampleTime();
		assertEquals(23, border.shape().outline().maxX);
		time.addAndGet(500_000_000L);
		border.sampleTime();
		assertEquals(13, border.shape().outline().maxX);
		var finished = border.shape();
		time.addAndGet(100_000_000L);
		border.sampleTime();
		assertSame(finished, border.shape());
	}

	@Test
	void zeroDurationAndReplacementStopTheOldTransition() {
		WorldBorder original = WorldBorder.createDefault();
		assertEquals(10, original.withLerpingSize(100, 20, 0).shape().outline().maxX);
		var expanding = original.withLerpingSize(20, 100, 8);
		assertEquals(10, expanding.shape().outline().maxX);
		expanding.tick();
		expanding.tick();
		assertEquals(15, expanding.shape().outline().maxX);
		assertEquals(40, expanding.withLerpingSize(20, 80, 0).shape().outline().maxX);
		var replacement = expanding.withLerpingSize(30, 12, 1);
		replacement.tick();
		assertEquals(6, replacement.shape().outline().maxX);
	}
}

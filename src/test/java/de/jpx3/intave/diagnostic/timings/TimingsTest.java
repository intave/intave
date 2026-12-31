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

package de.jpx3.intave.diagnostic.timings;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class TimingsTest {
  @Test
  void eventReportsOnlyIncludeRecordedEventsInDescendingTotalTime() {
    Timing first = Timings.eventTimingOf(new FirstEvent());
    Timing second = Timings.eventTimingOf(new SecondEvent());
    assertSame(first, Timings.eventTimingOf(new FirstEvent()));
    assertSame(second, Timings.lookupTimingByName("event/secondevent"));
    assertTrue(Timings.recorded(Timing.Type.EVENT).stream().noneMatch(entry -> entry.name().equals(first.name())));

    long calls = Timings.SERVER.recordedCalls();
    long nanos = Timings.SERVER.totalDurationNanos();
    first.recordDuration(10);
    second.recordDuration(8);
    second.recordDuration(7);

    List<String> names = Timings.recorded(Timing.Type.EVENT).stream().map(Timing.Snapshot::name).toList();
    assertTrue(names.contains(first.name()));
    assertTrue(names.contains(second.name()));
    assertTrue(names.indexOf(second.name()) < names.indexOf(first.name()));
    assertFalse(names.contains(Timings.SERVER.name()));
    assertEquals(calls + 3, Timings.SERVER.recordedCalls());
    assertEquals(nanos + 25, Timings.SERVER.totalDurationNanos());
  }

  @Test
  void simulatorTotalCountsEachSimulationOnceAndExcludesNestedWork() {
    Timing simulator = Timings.lookupTimingByName("Check/Movement/Simulator");
    long calls = simulator.recordedCalls();
    long nanos = simulator.totalDurationNanos();
    Timings.BASE_COLLISION.recordDuration(5);
    Timings.BASE_SIMULATION.recordDuration(15);
    Timings.BOAT_SIMULATION.recordDuration(10);
    Timings.ELYTRA_SIMULATION.recordDuration(20);
    assertEquals(calls + 3, simulator.recordedCalls());
    assertEquals(nanos + 45, simulator.totalDurationNanos());
  }

  private static class FirstEvent extends Event {
    @Override
    public HandlerList getHandlers() {
      throw new UnsupportedOperationException();
    }
  }

  private static final class SecondEvent extends FirstEvent {
  }
}

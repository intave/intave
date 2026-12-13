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

package de.jpx3.intave.module.violation;

import de.jpx3.intave.access.check.event.IntaveCommandExecutionEvent;
import de.jpx3.intave.check.network.Protocol;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.ViolationMetadata;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.*;

final class ViolationProcessorTest {
  private final ViolationProcessor processor = new ViolationProcessor();
  private final ViolationMetadata data = new ViolationMetadata();

  @Test
  void cancelledCommandsScheduleNeitherDispatchNorCloudReport() throws ReflectiveOperationException {
    var executor = Synchronizer.class.getDeclaredField("synchronizationExecutor");
    executor.setAccessible(true);
    Object previous = executor.get(null);
    List<Runnable> scheduled = new ArrayList<>();
    List<String> accepted = new ArrayList<>();
    try {
      executor.set(null, (Executor) scheduled::add);
      var event = IntaveCommandExecutionEvent.empty();
      event.copy(FakePlayerFactory.createPlayer(), "warn Alice", "physics", "test", "", 10, false);
      event.setCancelled(true);
      processor.scheduleCommand(UserRepository.fallback(), "warn %player%", "thresholds", event, accepted);
      assertTrue(scheduled.isEmpty());
      assertTrue(accepted.isEmpty());

      event.setCancelled(false);
      event.setCommand("intave internals staffalert Alice");
      processor.scheduleCommand(UserRepository.fallback(), "warn %player%", "thresholds", event, accepted);
      assertEquals(List.of("intave internals staffalert Alice"), accepted);
      assertEquals(1, scheduled.size());
    } finally {
      executor.set(null, previous);
    }
  }

  @Test
  void zeroPointReportsCannotAdvanceResetOrTriggerTheSpamLimit() {
    var diagnostic = report(0);
    data.detectionCounterReset = 10_000;
    data.detectionCounter = 301;
    for (int i = 0; i < 500; i++) {
      assertFalse(processor.exceedsSpamLimit(diagnostic, data, 11_000));
    }
    assertFalse(processor.exceedsSpamLimit(diagnostic, data, 21_000));
    assertEquals(301, data.detectionCounter);
    assertEquals(10_000, data.detectionCounterReset);
  }

  @Test
  void positiveReportsKeepTheExistingPostIncrementLimitAndTenSecondWindow() {
    var detection = report(0.5);
    for (int i = 0; i < 301; i++) {
      assertFalse(processor.exceedsSpamLimit(detection, data, 20_000));
    }
    assertFalse(processor.exceedsSpamLimit(report(1).complete(), data, 20_000));
    assertEquals(301, data.detectionCounter);
    assertTrue(processor.exceedsSpamLimit(detection, data, 30_000));
    assertFalse(processor.exceedsSpamLimit(detection, data, 30_001));
    assertEquals(1, data.detectionCounter);
  }

  private ViolationContext report(double points) {
    return ViolationContext.of(Violation.builderFor(Protocol.class)
      .forPlayer(FakePlayerFactory.createPlayer()).withMessage("test").withVL(points).build());
  }
}

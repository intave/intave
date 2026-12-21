package de.jpx3.intave.executor.task;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class TaskSchedulerTest {
  private final List<Runnable> cancelled = new ArrayList<>();
  private final TaskScheduler<Runnable> scheduler = new TaskScheduler<>() {
    @Override void startSync(Task task) { schedule(task, run -> run); }
    @Override void startAsync(Task task) { startSync(task); }
    @Override void cancel(Runnable handle) { cancelled.add(handle); }
  };

  @Test
  void oneShotCanFinishBeforeSubmissionReturns() {
    AtomicInteger runs = new AtomicInteger();
    Task task = Tasks.delayed(runs::incrementAndGet, 0);
    for (int i = 0; i < 2; i++) {
      scheduler.schedule(task, run -> {
        run.run();
        return run;
      });
    }
    scheduler.stopAll();
    assertEquals(2, runs.get());
    assertTrue(cancelled.isEmpty());
  }

  @Test
  void failedOneShotCanBeScheduledAgain() {
    Task task = Tasks.delayed(() -> { throw new IllegalStateException("Failed"); }, 0);
    scheduler.schedule(task, callback -> {
      assertThrows(IllegalStateException.class, callback::run);
      return callback;
    });
    scheduler.startSync(task);
    scheduler.stopAll();
    assertEquals(1, cancelled.size());
  }

  @Test
  void rejectedAndRetiredSubmissionsRemainRetryable() {
    Task task = Tasks.delayed(() -> {}, 1);
    scheduler.schedule(task, run -> null);
    assertThrows(IllegalStateException.class, () -> scheduler.schedule(task, run -> {
      throw new IllegalStateException("Rejected");
    }));
    scheduler.startSync(task);
    scheduler.stop(task);
    assertEquals(1, cancelled.size());
  }

  @Test
  void cancellationDuringSubmissionCancelsTheReturnedHandle() {
    Task task = Tasks.delayed(() -> {}, 1);
    scheduler.schedule(task, run -> {
      scheduler.stop(task);
      return run;
    });
    scheduler.stopAll();
    assertEquals(1, cancelled.size());
  }

  @Test
  void lateOneShotCompletionCannotRemoveItsReplacement() {
    Task task = Tasks.delayed(() -> {}, 1);
    scheduler.startSync(task);
    scheduler.stop(task);
    scheduler.startSync(task);
    cancelled.get(0).run();
    assertThrows(IllegalStateException.class, () -> scheduler.startSync(task));
    scheduler.stopAll();
    assertEquals(2, cancelled.size());
  }

  @Test
  void repeatingTaskStaysRegisteredUntilStopped() {
    AtomicInteger runs = new AtomicInteger();
    Task task = Tasks.periodic(runs::incrementAndGet, 0, 5);
    scheduler.schedule(task, run -> {
      run.run();
      run.run();
      return run;
    });
    assertEquals(2, runs.get());
    assertThrows(IllegalStateException.class, () -> scheduler.startSync(task));
    scheduler.stopAll();
    scheduler.stop(task);
    assertEquals(1, cancelled.size());
  }
}

package de.jpx3.intave.check;

import ac.intave.access.check.CheckStatisticsAccess;

import java.util.concurrent.atomic.LongAdder;

public final class CheckStatistics implements CheckStatisticsAccess {
  private final LongAdder totalProcessed = new LongAdder();
  private final LongAdder totalViolations = new LongAdder();
  private final LongAdder totalPassed = new LongAdder();
  private final LongAdder totalFails = new LongAdder();

  public void increasePasses() {
    totalPassed.increment();
  }

  public void increaseFails() {
    totalFails.increment();
  }

  public void increaseViolations() {
    totalViolations.increment();
  }

  public void increaseTotal() {
    totalProcessed.increment();
  }

  @Override
  public long totalViolations() {
    return totalViolations.sum();
  }

  public long totalProcessed() {
    return totalProcessed.sum();
  }

  @Override
  public long totalProcesses() {
    return totalProcessed();
  }

  @Override
  public long totalPasses() {
    return totalPassed.sum();
  }

  @Override
  public long totalFails() {
    return totalFails.sum();
  }
}

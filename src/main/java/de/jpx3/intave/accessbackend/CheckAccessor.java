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

package de.jpx3.intave.accessbackend;

import ac.intave.access.check.Check;
import ac.intave.access.check.CheckAccess;
import ac.intave.access.check.CheckPerformance;
import ac.intave.access.check.CheckSettings;
import ac.intave.access.check.CheckStatisticsAccess;
import ac.intave.access.check.CommandThresholds;
import ac.intave.access.check.MitigationStrategy;
import ac.intave.access.check.ViolationKey;
import de.jpx3.intave.accessbackend.player.PlayerAccessor;
import de.jpx3.intave.check.CheckService;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public final class CheckAccessor implements CheckAccess {
  private final CheckService checks;
  private final de.jpx3.intave.check.Check check;
  private final String requestedName;

  CheckAccessor(CheckService checks, de.jpx3.intave.check.Check check, String requestedName) {
    this.checks = checks;
    this.check = check;
    this.requestedName = requestedName;
  }

  @Override
  public String name() {
    return check.name();
  }

  @Override
  public Check enumCheck() {
    return Check.fromName(name());
  }

  @Override
  public boolean enabled() {
    return check.enabled();
  }

  @Override
  public CheckSettings settings() {
    return check.configuration().snapshot();
  }

  @Override
  public Optional<CheckPerformance> performance() {
    return check.performance();
  }

  @Override
  public double violationLevelOf(UUID playerId, String threshold) {
    return PlayerAccessor.of(playerId).violationLevel(requestedName, threshold);
  }

  @Override
  public void addViolationPoints(UUID playerId, String threshold, double amount) {
    PlayerAccessor.of(playerId).addViolationPoints(requestedName, threshold, amount);
  }

  @Override
  public void resetViolationLevel(UUID playerId, String threshold) {
    PlayerAccessor.of(playerId).resetViolationLevel(requestedName, threshold);
  }

  @Override
  public void setMitigationStrategy(MitigationStrategy strategy) {
    if (mitigationStrategy() == MitigationStrategy.NOT_SUPPORTED) {
      throw new UnsupportedOperationException("Check " + name() + " does not support a mitigation strategy");
    }
    check.setMitigationStrategy(Objects.requireNonNull(strategy, "strategy"));
  }

  @Override
  public MitigationStrategy mitigationStrategy() {
    return check.mitigationStrategy();
  }

  @Override
  public Map<Integer, List<String>> commandsOf(String threshold) {
    return thresholds(threshold).commands();
  }

  @Override
  public CommandThresholds thresholds(String threshold) {
    ViolationKey key = ViolationKey.of(requestedName, threshold);
    de.jpx3.intave.check.Check owner = checks.searchCheck(key.check().key());
    return new CommandThresholds(owner.configuration().settings().thresholdsBy(key.threshold()));
  }

  @Override
  public CheckStatisticsAccess statistics() {
    return check.baseStatistics();
  }
}

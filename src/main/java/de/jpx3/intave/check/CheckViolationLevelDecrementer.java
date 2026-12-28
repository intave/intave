package de.jpx3.intave.check;

import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.ViolationMetadata;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class CheckViolationLevelDecrementer {
  private final String checkName;
  private final String thresholdKey;
  private final double limitPerSecond;

  public CheckViolationLevelDecrementer(
    Check check, double limitPerSecond
  ) {
    this(check, "thresholds", limitPerSecond);
  }

  public CheckViolationLevelDecrementer(
    Check check, String thresholdKey, double limitPerSecond
  ) {
    this.checkName = check.configurationKey();
    this.thresholdKey = thresholdKey;
    this.limitPerSecond = limitPerSecond;
  }

  public void decrement(User user, double amount) {
    ViolationMetadata violationLevelData = user.meta().violationLevel();
    Map<String, Map<String, Double>> violationLevel = violationLevelData.violationLevel;
    Map<String, Map<String, Double>> violationLevelGainedCounter = violationLevelData.violationLevelGainedCounter;
    Map<String, Map<String, Long>> lastViolationLevelGainedCounterReset = violationLevelData.lastViolationLevelGainedCounterReset;
    long lastReset = accessValueFromVLMap(lastViolationLevelGainedCounterReset, System.currentTimeMillis());
    if (System.currentTimeMillis() - lastReset > 1000) {
      putValueInVLMap(violationLevelGainedCounter, 0d);
      putValueInVLMap(lastViolationLevelGainedCounterReset, System.currentTimeMillis());
    }
    double recentlyGainedVl = accessValueFromVLMap(violationLevelGainedCounter, 0d);
    recentlyGainedVl += amount;
    if (recentlyGainedVl > limitPerSecond) {
      return;
    }
    violationLevel.computeIfAbsent(checkName, ignored -> new ConcurrentHashMap<>())
      .compute(thresholdKey, (key, current) -> MathHelper.minmax(0, (current == null ? 0d : current) - amount, 1000));
  }

  public <T> T accessValueFromVLMap(Map<String, Map<String, T>> map, T def) {
    return map.computeIfAbsent(checkName, s -> new ConcurrentHashMap<>()).computeIfAbsent(thresholdKey, s -> def);
  }

  public <T> T putValueInVLMap(Map<String, Map<String, T>> map, T set) {
    return map.computeIfAbsent(checkName, s -> new ConcurrentHashMap<>()).put(thresholdKey, set);
  }
}

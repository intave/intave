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

package de.jpx3.intave.accessbackend.player;

import ac.intave.access.check.Check;
import ac.intave.access.check.ViolationKey;
import ac.intave.access.player.PlayerAccess;
import ac.intave.access.player.UnknownPlayerException;
import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.diagnostic.ConsoleOutput;
import de.jpx3.intave.klass.trace.Caller;
import de.jpx3.intave.klass.trace.PluginInvocation;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserLocal;
import de.jpx3.intave.user.UserRepository;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class PlayerAccessor implements PlayerAccess {
  private static final UserLocal<PlayerAccessor> ACCESSORS = UserLocal.withInitial(PlayerAccessor::new);

  private final User user;
  private final PlayerClickStatisticsAccessor clicks = new PlayerClickStatisticsAccessor();
  private final PlayerNetStatisticsAccessor connection;

  private PlayerAccessor(User user) {
    this.user = user;
    this.connection = new PlayerNetStatisticsAccessor(user);
  }

  public static PlayerAccessor of(UUID playerId) {
    User user = UserRepository.userOf(Objects.requireNonNull(playerId, "playerId"));
    if (!user.hasPlayer()) {
      throw new UnknownPlayerException("No tracked player " + playerId);
    }
    return of(user);
  }

  public static PlayerAccessor of(User user) {
    return ACCESSORS.getForSession(user, access -> access.user);
  }

  public void completeClientTick() {
    connection.sampleTraffic();
    clicks.tick();
  }

  @Override
  public UUID id() {
    return user.id();
  }

  @Override
  public String name() {
    return user.name();
  }

  @Override
  public Instant joinedAt() {
    return Instant.ofEpochMilli(user.joined());
  }

  @Override
  public int protocolVersion() {
    return user.protocolVersion();
  }

  private Map<String, Map<String, Double>> levels() {
    return user.meta().violationLevel().violationLevel;
  }

  @Override
  public Map<ViolationKey, Double> violationLevels() {
    Map<ViolationKey, Double> snapshot = new LinkedHashMap<>();
    levels().forEach((name, thresholds) -> {
      if (Check.fromName(name) != null) {
        thresholds.forEach((path, level) -> snapshot.put(ViolationKey.of(name, path), level));
      }
    });
    return Collections.unmodifiableMap(snapshot);
  }

  @Override
  public double violationLevel(String check, String threshold) {
    ViolationKey key = ViolationKey.of(check, threshold);
    return levels().getOrDefault(key.check().key(), Collections.emptyMap()).getOrDefault(key.threshold(), 0.0);
  }

  @Override
  public void addViolationPoints(String check, String threshold, double amount) {
    if (!Double.isFinite(amount)) {
      throw new IllegalArgumentException("Expected a finite amount");
    }
    ViolationKey key = ViolationKey.of(check, threshold);
    Map<String, Double> thresholds = levels().computeIfAbsent(key.check().key(), ignored -> new ConcurrentHashMap<>());
    thresholds.compute(key.threshold(), (path, current) ->
      Math.max(0, Math.min(1000, (current == null ? 0.0 : current) + amount)));
  }

  @Override
  public void resetViolationLevel(String check, String threshold) {
    ViolationKey key = ViolationKey.of(check, threshold);
    Map<String, Double> thresholds = levels().get(key.check().key());
    if (thresholds != null) {
      thresholds.remove(key.threshold());
    }
  }

  @Override
  public TrustFactor trustFactor() {
    return user.trustFactor();
  }

  @Override
  @Deprecated
  public void setTrustFactor(TrustFactor factor) {
    user.setTrustFactor(Objects.requireNonNull(factor, "factor"));
    if (ConsoleOutput.TRUSTFACTOR_DEBUG) {
      PluginInvocation caller = Caller.pluginInfo(true);
      String origin = caller == null ? "unknown origin" : "plugin " + caller.pluginName() + " in class " + caller.className();
      IntaveLogger.logger().info("Changed trustfactor of " + name() + " to " + factor.name() + " (" + origin + ")");
    }
  }

  @Override
  public PlayerClickStatisticsAccessor clicks() {
    return clicks;
  }

  @Override
  public PlayerNetStatisticsAccessor connection() {
    return connection;
  }
}

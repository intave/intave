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

package de.jpx3.intave.module.trustfactor;

import ac.intave.access.player.trust.TrustFactor;
import ac.intave.access.player.trust.TrustFactorResolver;

import de.jpx3.intave.module.Modules;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.storage.LongTermViolationStorage;
import de.jpx3.intave.user.storage.PlaytimeStorage;
import de.jpx3.intave.user.storage.StorageViolationEvent;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public final class StorageTrustfactorResolver implements TrustFactorResolver {
  @Override
  public void resolve(UUID playerId, Consumer<TrustFactor> callback) {
    User user = UserRepository.userOf(playerId);
    if (!user.hasPlayer()) {
      return;
    }
    user.onStorageReady(ignored -> callback.accept(calculateTrustFactor(user)));
  }

  private TrustFactor calculateTrustFactor(User user) {
    PlaytimeStorage playtime = user.storageOf(PlaytimeStorage.class);
    LongTermViolationStorage history = user.storageOf(LongTermViolationStorage.class);
    if (playtime == null || history == null) {
      return Modules.trustFactors().defaultTrustFactor();
    }
    TrustFactor factor = playtimeFactor(playtime.minutesPlayed() / 60, playtime.totalJoins());
    for (StorageViolationEvent violation : history.violations()) {
      if ("cloud".equals(violation.checkName()) || "killaura".equals(violation.checkName())
        || violation.timePassedSince() < TimeUnit.MINUTES.toMillis(15)) {
        factor = factor.unsafer();
      }
    }
    return factor;
  }

  private TrustFactor playtimeFactor(long hours, long joins) {
    if (hours > 500 && joins > 1000) {
      return TrustFactor.GREEN;
    }
    if (hours > 100 && joins > 100) {
      return TrustFactor.YELLOW;
    }
    if (hours > 5 && joins > 10) {
      return TrustFactor.ORANGE;
    }
    return TrustFactor.RED;
  }

  @Override
  public String toString() {
    return "AutoTrustfactor";
  }
}

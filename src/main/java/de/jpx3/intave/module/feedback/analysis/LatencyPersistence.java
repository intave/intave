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

package de.jpx3.intave.module.feedback.analysis;

import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.storage.FeedbackAnalysisStorage;
import de.jpx3.intave.user.storage.LatencyStorage;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public final class LatencyPersistence extends Module {
  @BukkitEventSubscription
  public void on(PlayerJoinEvent join) {
    User user = UserRepository.userOf(join.getPlayer());
    user.onStorageReady(storage -> {
      LatencyStorage histogram = user.storageOf(LatencyStorage.class);
      user.meta().violationLevel().backtrackVL = histogram.backtrackVL;
      user.meta().connection().feedback().latency().load(user.storageOf(FeedbackAnalysisStorage.class), histogram);
    });
  }

  @BukkitEventSubscription
  public void on(PlayerQuitEvent quit) {
    User user = UserRepository.userOf(quit.getPlayer());
    user.onStorageReady(storage -> {
      LatencyStorage histogram = user.storageOf(LatencyStorage.class);
      user.meta().connection().feedback().latency().save(user.storageOf(FeedbackAnalysisStorage.class), histogram);
      histogram.backtrackVL = (int) user.meta().violationLevel().backtrackVL;
    });
  }
}

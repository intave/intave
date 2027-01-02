/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.module.mitigate.combat;

import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.user.User;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

import java.util.function.BiConsumer;

public final class HurtTimeMitigation extends CombatMitigation<HurtTimeSettings> {
  private final BiConsumer<Runnable, Integer> schedule;
  private volatile Runnable pending;

  public HurtTimeMitigation(User user) {
    this(user, (action, ticks) -> Synchronizer.synchronizeDelayed(user, action, ticks));
  }

  HurtTimeMitigation(User user, BiConsumer<Runnable, Integer> schedule) {
    super(user);
    this.schedule = schedule;
  }

  @Override
  public void enable(HurtTimeSettings settings) {
    disable();
    super.enable(settings);
  }

  @Override
  public void disable() {
    super.disable();
    Runnable restore = pending;
    if (restore != null) {
      schedule.accept(restore, 0);
    }
  }

  @BukkitEventSubscription(priority = EventPriority.LOWEST, ignoreCancelled = true)
  public void onAttack(EntityDamageByEntityEvent event) {
    HurtTimeSettings settings = selectedConfig();
    if (settings == null || pending != null || settings.additionalTicks == 0 || !isOutgoingAttack(event)
      || (settings.legacyOnly && user.meta().protocol().combatUpdate()) || !settings.shouldApply()) {
      return;
    }
    Player player = user.player();
    int original = player.getMaximumNoDamageTicks();
    int adjusted = (int) Math.max(0, Math.min(Integer.MAX_VALUE, (long) original + settings.additionalTicks));
    if (adjusted == original) {
      return;
    }
    player.setMaximumNoDamageTicks(adjusted);
    Runnable restore = new Runnable() {
      @Override
      public void run() {
        if (pending != this) {
          return;
        }
        pending = null;
        Player current = user.player();
        if (current.getMaximumNoDamageTicks() == adjusted) {
          current.setMaximumNoDamageTicks(original);
        }
      }
    };
    pending = restore;
    try {
      schedule.accept(restore, settings.changeDurationTicks);
    } catch (RuntimeException failure) {
      restore.run();
      throw failure;
    }
  }
}

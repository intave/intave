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

import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.user.User;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class CancelAttackMitigation extends CombatMitigation<AttackCancellationSettings> {
  private final Map<Integer, Long> nextHitMillis = new ConcurrentHashMap<>();

  public CancelAttackMitigation(User user) {
    super(user);
  }

  @Override
  public void enable(AttackCancellationSettings settings) {
    nextHitMillis.clear();
    super.enable(settings);
  }

  @BukkitEventSubscription(priority = EventPriority.LOWEST, ignoreCancelled = true)
  public void onAttack(EntityDamageByEntityEvent event) {
    AttackCancellationSettings settings = selectedConfig();
    if (settings == null || !isOutgoingAttack(event)
      || (settings.legacyOnly && user.meta().protocol().combatUpdate())
      || (settings.playersOnly && !(event.getEntity() instanceof Player))) {
      return;
    }
    List<Integer> intervals = settings.intervalsMillis;
    if (!intervals.isEmpty()) {
      int target = settings.perTarget ? event.getEntity().getEntityId() : 0;
      long now = System.currentTimeMillis();
      if (now >= nextHitMillis.getOrDefault(target, 0L)) {
        nextHitMillis.put(target, now + CombatSettings.sample(intervals));
        return;
      }
    }
    if (settings.shouldApply()) {
      String reason = intervals.isEmpty() ? "cancel" : "ht/jitter";
      correct(settings, CorrectionType.ATTACK_PREVENTION, reason, () -> event.setCancelled(true));
    }
  }
}

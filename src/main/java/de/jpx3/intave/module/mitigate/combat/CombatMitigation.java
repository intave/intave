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

import de.jpx3.intave.check.Check;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.mitigate.Mitigation;
import de.jpx3.intave.module.mitigate.MitigationRequirement;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

import java.util.Collections;
import java.util.Set;

import static ac.intave.access.player.trust.TrustFactor.RED;
import static de.jpx3.intave.module.mitigate.MitigationRequirement.BUKKIT_REQUIRED;
import static org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK;

public abstract class CombatMitigation<T extends CombatSettings> extends Mitigation<T> {
  protected CombatMitigation(User user) {
    super(user);
  }

  @Override
  public Set<MitigationRequirement> requirementSet() {
    return Collections.singleton(BUKKIT_REQUIRED);
  }

  protected final boolean isOutgoingAttack(EntityDamageByEntityEvent event) {
    return isAttack(event) && event.getDamager() == user.player() && isEligibleOpponent(event.getEntity());
  }

  protected final boolean isIncomingAttack(EntityDamageByEntityEvent event) {
    return isAttack(event) && event.getEntity() == user.player() && isEligibleOpponent(event.getDamager());
  }

  protected final boolean isEligibleOpponent(Entity entity) {
    return !(entity instanceof Player) || !UserRepository.userOf((Player) entity).trustFactor().atOrBelow(RED);
  }

  protected final boolean isAttack(EntityDamageByEntityEvent event) {
    return !event.isCancelled() && event.getCause() == ENTITY_ATTACK
      && event.getDamager() instanceof Player && event.getEntity() instanceof LivingEntity;
  }

  protected final boolean correct(T settings, CorrectionType type, String reason, Runnable action) {
    if (selectedConfig() != settings) {
      return false;
    }
    Class<? extends Check> source = settings.source();
    Correction.Builder builder = source == null ? Correction.forUnattributedMitigation() : Correction.builderFor(source);
    Correction correction = builder.withType(type).withReason(reason).build();
    return Modules.correctionProcessor().apply(user, correction, action);
  }
}

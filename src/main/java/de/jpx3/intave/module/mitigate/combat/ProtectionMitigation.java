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
import de.jpx3.intave.player.DamageModify;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.InventoryMetadata;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageModifier;
import org.bukkit.inventory.ItemStack;

import static de.jpx3.intave.module.mitigate.combat.ProtectionSettings.Mode.STRENGTHEN_ARMOR;
import static de.jpx3.intave.module.mitigate.combat.ProtectionSettings.Mode.WEAKEN_BLOCKING;
import static org.bukkit.event.entity.EntityDamageEvent.DamageModifier.ARMOR;
import static org.bukkit.event.entity.EntityDamageEvent.DamageModifier.BLOCKING;

public final class ProtectionMitigation extends CombatMitigation<ProtectionSettings> {
  public ProtectionMitigation(User user) {
    super(user);
  }

  @BukkitEventSubscription(priority = EventPriority.LOWEST, ignoreCancelled = true)
  public void onAttack(EntityDamageByEntityEvent event) {
    ProtectionSettings settings = selectedConfig();
    if (settings == null || settings.strength == 0) {
      return;
    }
    boolean strengthen = settings.mode == STRENGTHEN_ARMOR;
    boolean eligible = strengthen ? isOutgoingAttack(event) : isIncomingAttack(event);
    if (!eligible) {
      return;
    }
    DamageModifier modifier = settings.mode == WEAKEN_BLOCKING ? BLOCKING : ARMOR;
    if (event.getDamage(modifier) >= -settings.threshold || !settings.shouldApply()) {
      return;
    }
    if (modifier == BLOCKING) {
      InventoryMetadata inventory = user.meta().inventory();
      if (user.meta().protocol().combatUpdate() || holdsShield(inventory.heldItem()) || holdsShield(inventory.offhandItem())) {
        return;
      }
    }
    CorrectionType type = strengthen ? CorrectionType.DAMAGE_REDUCTION : CorrectionType.DAMAGE_INCREASE;
    correct(settings, type, settings.mode.reason, () -> DamageModify.modifyDamageApplier(event, modifier, settings::adjust));
  }

  private boolean holdsShield(ItemStack item) {
    return item != null && item.getType().name().contains("SHIELD");
  }
}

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

import com.google.common.collect.ImmutableMap;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.player.DamageModify;
import de.jpx3.intave.user.User;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.inventory.ItemStack;

import java.util.Map;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

import static org.bukkit.event.entity.EntityDamageEvent.DamageModifier.BASE;

public final class DamageReductionMitigation extends CombatMitigation<DamageReductionSettings> {
  private static final Map<String, Predicate<Hit>> CONDITIONS = ImmutableMap.of(
    "matching_armor", Hit::hasMatchingArmor,
    "different_armor", hit -> !hit.hasMatchingArmor(),
    "legacy_combat", hit -> !hit.attacker().meta().protocol().combatUpdate(),
    "modern_combat", hit -> hit.attacker().meta().protocol().combatUpdate(),
    "player_target", hit -> hit.target() instanceof Player
  );
  private static final Map<String, ToDoubleFunction<Hit>> FORMULAS = ImmutableMap.of(
    DamageReductionSettings.BASE_DAMAGE, Hit::baseDamage,
    "regular_damage", hit -> DamageModify.attackDamageOf(hit.attacker().player())
      + DamageModify.sharpnessDamageOf(hit.attacker().meta().inventory().heldItem()),
    "attacker_health", hit -> hit.attacker().player().getHealth(),
    "target_health", hit -> hit.target().getHealth()
  );

  private final Map<String, Predicate<Hit>> conditions;
  private final Map<String, ToDoubleFunction<Hit>> formulas;

  public DamageReductionMitigation(User user) {
    super(user);
    conditions = CONDITIONS;
    formulas = FORMULAS;
  }

  public DamageReductionMitigation(User user, Map<String, Predicate<Hit>> conditions, Map<String, ToDoubleFunction<Hit>> formulas) {
    super(user);
    this.conditions = ImmutableMap.<String, Predicate<Hit>>builder().putAll(CONDITIONS).putAll(conditions).build();
    this.formulas = ImmutableMap.<String, ToDoubleFunction<Hit>>builder().putAll(FORMULAS).putAll(formulas).build();
  }

  @Override
  public void enable(DamageReductionSettings settings) {
    for (String condition : settings.conditions()) {
      if (!conditions.containsKey(condition)) {
        throw new IllegalArgumentException("Unknown damage condition " + condition);
      }
    }
    if (!formulas.containsKey(settings.formula())) {
      throw new IllegalArgumentException("Unknown damage formula " + settings.formula());
    }
    super.enable(settings);
  }

  @BukkitEventSubscription(priority = EventPriority.LOWEST, ignoreCancelled = true)
  public void onAttack(EntityDamageByEntityEvent event) {
    DamageReductionSettings settings = selectedConfig();
    if (settings == null || !isOutgoingAttack(event)) {
      return;
    }
    Hit hit = new Hit(user, (LivingEntity) event.getEntity(), event.getDamage(BASE));
    for (String condition : settings.conditions()) {
      if (!conditions.get(condition).test(hit)) {
        return;
      }
    }
    if (!settings.shouldApply()) {
      return;
    }
    double formulaDamage = formulas.get(settings.formula()).applyAsDouble(hit);
    double damage = settings.damageFor(hit, formulaDamage);
    if (damage >= hit.baseDamage()) {
      return;
    }
    String reason = settings.formula().equals("regular_damage") ? "dmg/criticals" : "dmg/reduction";
    correct(settings, CorrectionType.DAMAGE_REDUCTION, reason, () -> {
      event.setDamage(BASE, damage);
      DamageModify.refreshModifiers(event);
    });
  }

  public static final class Hit {
    private final User attacker;
    private final LivingEntity target;
    private final double baseDamage;

    private Hit(User attacker, LivingEntity target, double baseDamage) {
      this.attacker = attacker;
      this.target = target;
      this.baseDamage = baseDamage;
    }

    public User attacker() {
      return attacker;
    }

    public LivingEntity target() {
      return target;
    }

    public double baseDamage() {
      return baseDamage;
    }

    public boolean hasMatchingArmor() {
      if (!(target instanceof Player)) {
        return false;
      }
      ItemStack[] first = attacker.player().getInventory().getArmorContents();
      ItemStack[] second = ((Player) target).getInventory().getArmorContents();
      for (int i = 0; i < first.length; i++) {
        if (first[i] == second[i]) {
          continue;
        }
        if (first[i] == null || second[i] == null || first[i].getType() != second[i].getType()) {
          return false;
        }
      }
      return true;
    }
  }
}

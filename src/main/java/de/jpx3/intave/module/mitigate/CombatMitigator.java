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

package de.jpx3.intave.module.mitigate;

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.contract.immutable.ArmSwing;
import de.jpx3.intave.packet.contract.mutable.MutableEntityVelocityPacket;
import de.jpx3.intave.player.DamageModify;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.InventoryMetadata;
import de.jpx3.intave.user.meta.PunishmentMetadata;
import de.jpx3.intave.user.meta.PunishmentMetadata.AttackNerfer;
import de.jpx3.intave.user.storage.NerferStorage;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import org.bukkit.inventory.ItemStack;

import static ac.intave.access.player.trust.TrustFactor.RED;
import static ac.intave.access.player.trust.TrustFactor.BYPASS;
import static de.jpx3.intave.module.mitigate.AttackNerfStrategy.RECEIVE_MORE_KNOCKBACK;
import static org.bukkit.event.entity.EntityDamageEvent.DamageModifier.ARMOR;
import static org.bukkit.event.entity.EntityDamageEvent.DamageModifier.BASE;
import static org.bukkit.event.entity.EntityDamageEvent.DamageModifier.BLOCKING;

public final class CombatMitigator extends Module {

  @BukkitEventSubscription
  public void on(PlayerJoinEvent event) {
    Player player = event.getPlayer();
    User user = UserRepository.userOf(player);
    user.onStorageReady(storage -> storageLoad(user));
  }

  @BukkitEventSubscription
  public void on(PlayerQuitEvent event) {
    Player player = event.getPlayer();
    User user = UserRepository.userOf(player);
    user.onStorageReady(storage -> storageSave(user));
  }

  private static final long ONE_HOUR_IN_MILLIS = 1000 * 60 * 60;

  public void storageLoad(User user) {
    NerferStorage nerferStorage = user.storageOf(NerferStorage.class);
    if (System.currentTimeMillis() - nerferStorage.savedAt() > ONE_HOUR_IN_MILLIS) {
      nerferStorage.clearNerfers();
      return;
    }
    Map<String, Long> nerfers = nerferStorage.nerfers();
    nerfers.forEach((name, expires) -> {
      AttackNerfStrategy nerfStrategy = AttackNerfStrategy.byName(name);
      if (nerfStrategy == null) {
        return;
      }
      AttackNerfer nerfer = user.meta().punishment().nerferOfType(nerfStrategy);
      notify(user, nerfer, "00");
      nerfer.activateUntil(expires);
    });
  }

  public void storageSave(User user) {
    NerferStorage nerferStorage = user.storageOf(NerferStorage.class);
    // IP rules are restored by the cloud after checking the new connection's network and IP.
    for (AttackNerfer nerfer : user.meta().punishment().allNerfers()) {
      if (nerfer.activeForAccount()) {
        nerferStorage.addNerfer(nerfer.strategy().typeName(), nerfer.accountExpiry());
      }
    }
  }

  // [-0.36565704  1.19629782 -1.41612646  0.65648595]
  private final double[] velocityPolynomialCoefficients = new double[] {
    -0.36565704, 1.19629782, -1.41612646, 0.65648595
  };

  private double polyEval(double x) {
    /*
        for pv in p:
        y = y * x + pv
     */
    double y = 0;
    for (double pv : velocityPolynomialCoefficients) {
      y = y * x + pv;
    }
    return y;
  }

  @OnReceive
  public void onArmAnimationPacket(User user, ArmSwing packet) {
    user.meta().punishment().lastSwing = System.currentTimeMillis();
  }

  @OnSend
  public void onVelocityPacket(User user, MutableEntityVelocityPacket packet) {
    int entityId = user.entityId();
    if (packet.entityId() != entityId) {
      return;
    }
    for (Player onlinePlayer : Bukkit.getOnlinePlayers()) {
      User otherUser = UserRepository.userOf(onlinePlayer);
      int lastAttacked = otherUser.meta().punishment().lastLowVelocityApplyId;
      if (lastAttacked != entityId) {
        continue;
      }

      otherUser.meta().punishment().lastLowVelocityApplyId = -1;

      long sinceLastSwing = System.currentTimeMillis() - user.meta().punishment().lastSwing;

      Position legitPosition = user.meta().movement().position();
      Position cheatPosition = otherUser.meta().movement().position();

      Rotation rotation = legitPosition.rotationTo(cheatPosition);
      float yawRequired = rotation.yaw();
      float actualYaw = user.meta().movement().rotationYaw();

      double yawDiff = MathHelper.distanceInDegrees(yawRequired, actualYaw);
      if (yawDiff > 60 || sinceLastSwing > 1000) {
        continue;
      }

      double ratio = 1;
      int reduceTicks = ThreadLocalRandom.current().nextInt(0, 3);
      if (reduceTicks == 0) {
        ratio = 0.8;
      }
      for (int i = 0; i < reduceTicks; i++) {
        ratio *= 0.6;
      }
      AttackNerfer nerfer = otherUser.meta().punishment().nerferOfType(AttackNerfStrategy.APPLY_LESS_KNOCKBACK);
      modifyKnockback(otherUser, nerfer, packet.motion(), ratio);
      return;
    }

    PunishmentMetadata punishment = user.meta().punishment();
    if (
      punishment.nerferOfType(RECEIVE_MORE_KNOCKBACK).active() &&
      punishment.velocityIncreaseTokens > 0
    ) {
      Motion motion = packet.motion();
      double velocityAdd = polyEval(MathHelper.minmax(0, motion.horizontalLength(), 1));

      // randomize a bit
      velocityAdd += ThreadLocalRandom.current().nextGaussian() * 0.333;

      double factor = 1 + MathHelper.minmax(0, velocityAdd, 0.6);
      if (modifyKnockback(user, punishment.nerferOfType(RECEIVE_MORE_KNOCKBACK), motion, factor)) {
        punishment.velocityIncreaseTokens--;
      }
    }

    long lastVelocityIncreaseReset = punishment.lastVelocityIncreaseReset;
    // reset 1 token per 10 seconds
    double tokenGain = (System.currentTimeMillis() - lastVelocityIncreaseReset) / 10000d;
    punishment.velocityIncreaseTokens = MathHelper.minmax(-1, punishment.velocityIncreaseTokens + tokenGain, 6);
    punishment.lastVelocityIncreaseReset = System.currentTimeMillis();
  }

  private boolean modifyKnockback(User user, AttackNerfer nerfer, Motion motion, double factor) {
    if (factor == 1 || motion.horizontalLength() == 0) {
      // The sampled mitigation still spends its token, but the packet is unchanged.
      return true;
    }
    Correction correction = correction(nerfer, CorrectionType.KNOCKBACK_MODIFICATION);
    return Modules.correctionProcessor().apply(user, correction, () -> motion.multiplyXZByFactor(factor));
  }

  @BukkitEventSubscription(priority = EventPriority.LOWEST, ignoreCancelled = true)
  public void receiveAttack(EntityDamageByEntityEvent event) {
    Entity attacker = event.getDamager();
    Entity attacked = event.getEntity();
    if (event.isCancelled() || !(attacker instanceof Player) || !(attacked instanceof LivingEntity)
      || event.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) {
      return;
    }
    Player player = (Player) attacker;
    User user = UserRepository.userOf(player);
    PunishmentMetadata punishmentData = user.meta().punishment();

    boolean attackerHasRedTrust = user.trustFactor().atOrBelow(RED);
    boolean attackedHasRedTrust = (attacked instanceof Player) && UserRepository.userOf((Player) attacked).trustFactor().atOrBelow(RED);

    for (AttackNerfer attackNerfer : punishmentData.allNerfers()) {
      if (attackNerfer.active() && !attackedHasRedTrust && !attackNerfer.inverseEvent()) {
        applyMitigation(user, attackNerfer, event);
      }
    }

    if (IntaveControl.DEBUG_ATTACK_DAMAGE_MODIFIERS) {
      user.sendMessage("");
      for (EntityDamageEvent.DamageModifier value : EntityDamageEvent.DamageModifier.values()) {
        double damage = event.getDamage(value);
        if (damage != 0) {
          user.sendMessage( value + " = " + damage);
        }
      }
    }

    if (event.isCancelled() || !(attacked instanceof Player)) {
      return;
    }

    if (((Player) attacked).getHealth() - event.getFinalDamage() < 0) {
      punishmentData.velocityIncreaseTokens = 6;
    }

    Player attackedPlayer = (Player) attacked;
    User attackedUser = UserRepository.userOf(attackedPlayer);

    punishmentData = attackedUser.meta().punishment();
    for (AttackNerfer attackNerfer : punishmentData.allNerfers()) {
      if (attackNerfer.active() && !attackerHasRedTrust && attackNerfer.inverseEvent()) {
        applyMitigation(attackedUser, attackNerfer, event);
      }
    }
  }

  private Correction correction(AttackNerfer nerfer, CorrectionType type) {
    Class<? extends Check> source = nerfer.source();
    Correction.Builder builder = source == null ? Correction.forUnattributedMitigation() : Correction.builderFor(source);
    return builder.withType(type).withReason(nerfer.name()).build();
  }

  private void applyMitigation(User user, AttackNerfer nerfer, EntityDamageByEntityEvent event) {
    if (event.isCancelled()) {
      return;
    }
    nerfer.markExecuted();
    Player player = user.player();
    Entity target = event.getEntity();
    double damage = event.getDamage(BASE);
    switch (nerfer.strategy()) {
      case GARBAGE_HITS:
        if (user.meta().protocol().combatUpdate() || allowHit(user.meta().punishment(), target.getEntityId())) {
          return;
        }
        // Fall through to the same prevention as a full attack block.
      case CANCEL:
      case SHORT_CANCEL:
      case HT_SPOOF:
        Modules.correctionProcessor().apply(user, correction(nerfer, CorrectionType.ATTACK_PREVENTION), () -> event.setCancelled(true));
        break;
      case CRITICALS:
        if (!user.meta().protocol().combatUpdate() && ThreadLocalRandom.current().nextDouble() > 0.5) {
          double regular = DamageModify.attackDamageOf(player) + DamageModify.sharpnessDamageOf(user.meta().inventory().heldItem());
          reduceDamage(user, nerfer, event, regular);
        }
        break;
      case DMG_HIGH:
        reduceDamage(user, nerfer, event, damage * 0.5);
        break;
      case DMG_MEDIUM:
        double spread = armorSimilarity(player, target) > 0.75 ? 0.05 : 0.175;
        double factor = Math.abs(ThreadLocalRandom.current().nextGaussian() * spread) + 0.77;
        reduceDamage(user, nerfer, event, damage * factor);
        break;
      case DMG_LIGHT:
        if (armorSimilarity(player, target) <= 0.75) {
          reduceDamage(user, nerfer, event, damage * 0.83);
        }
        break;
      case APPLY_LESS_KNOCKBACK:
        user.meta().punishment().lastLowVelocityApplyId = target.getEntityId();
        break;
      case HT_LIGHT:
        if (!user.meta().protocol().combatUpdate()) {
          HurttimeModifier.applyHurtTimeChangeTo(player, (int) (PunishmentMetadata.DAMAGE_CANCEL_LIGHT_DURATION / 50), 0);
        }
        break;
      case BLOCKING:
        InventoryMetadata inventory = user.meta().inventory();
        if (user.meta().protocol().combatUpdate() || holdsShield(inventory.heldItem()) || holdsShield(inventory.offhandItem())
          || event.getDamage(BLOCKING) >= 0) {
          return;
        }
        Modules.correctionProcessor().apply(user, correction(nerfer, CorrectionType.DAMAGE_INCREASE),
          () -> DamageModify.withNewDamageApplier(event, BLOCKING, current -> -0d));
        break;
      case DMG_ARMOR:
      case DMG_ARMOR_INEFFECTIVE:
        modifyArmor(user, nerfer, event);
        break;
      default:
        // Other strategies take effect on a velocity packet, a held attack or a combustion event.
        break;
    }
  }

  private void reduceDamage(User user, AttackNerfer nerfer, EntityDamageByEntityEvent event, double damage) {
    if (damage >= event.getDamage(BASE)) {
      return;
    }
    Modules.correctionProcessor().apply(user, correction(nerfer, CorrectionType.DAMAGE_REDUCTION), () -> {
      event.setDamage(BASE, damage);
      DamageModify.refreshModifiers(event);
    });
  }

  private void modifyArmor(User user, AttackNerfer nerfer, EntityDamageByEntityEvent event) {
    if (event.getDamage(ARMOR) >= -2) {
      return;
    }
    boolean weaken = nerfer.strategy() == AttackNerfStrategy.DMG_ARMOR_INEFFECTIVE;
    CorrectionType type = weaken ? CorrectionType.DAMAGE_INCREASE : CorrectionType.DAMAGE_REDUCTION;
    Modules.correctionProcessor().apply(user, correction(nerfer, type), () ->
      DamageModify.modifyDamageApplier(event, ARMOR, (damage, armor) -> {
        if (armor >= -2) {
          return armor;
        }
        double adjustment = (damage + armor) * 0.33;
        return weaken ? Math.min(armor + Math.max(adjustment, 1), -1) : armor - Math.min(adjustment, 1);
      }));
  }

  private boolean holdsShield(ItemStack item) {
    return item != null && item.getType().name().contains("SHIELD");
  }

  private double armorSimilarity(Player attacker, Entity target) {
    if (!(target instanceof Player)) {
      return 0;
    }
    ItemStack[] first = attacker.getEquipment().getArmorContents();
    ItemStack[] second = ((Player) target).getEquipment().getArmorContents();
    int matches = 0;
    for (int i = 0; i < first.length; i++) {
      if (first[i] == null || second[i] == null) {
        if (first[i] == second[i]) {
          matches++;
        }
      } else if (first[i].getType() == second[i].getType()) {
        matches++;
      }
    }
    return matches / 4.0;
  }

  private boolean allowHit(PunishmentMetadata punishment, int target) {
    long now = System.currentTimeMillis();
    if (now - punishment.lastTimeValidHurttimeAttack.getOrDefault(target, 0L) < punishment.hitDelay) {
      return false;
    }
    int random = ThreadLocalRandom.current().nextInt(-10, 10);
    punishment.hitDelay = random < 0 ? 550 : random < 5 ? 600 : 650;
    punishment.lastTimeValidHurttimeAttack.put(target, now);
    return true;
  }

  @BukkitEventSubscription
  public void on(AsyncPlayerChatEvent chat) {
    /*
    i keep this as a meme ~vento 2026

    if (IntaveControl.GOMME_MODE) {
      Player player = chat.getPlayer();
      User user = UserRepository.userOf(player);
      String message = chat.getMessage();
      List<String> badWords = Arrays.asList("augustus", "augus", "gustus", "ryu", "haze yt", "icarus", "eject");
      for (String badWord : badWords) {
        if (message.toLowerCase().contains(badWord) && user.trustFactor().atOrBelow(ORANGE)) {
          mitigatePermanently(user, AttackNerfStrategy.CRITICALS, "64");
          mitigatePermanently(user, AttackNerfStrategy.BLOCKING, "64");
          mitigatePermanently(user, AttackNerfStrategy.BURN_LONGER, "64");
          break;
        }
      }
    }
     */
  }

  @Deprecated
  public void mitigate(User user, AttackNerfStrategy type, Class<? extends Check> source, String checkId) {
    if (type == AttackNerfStrategy.BLOCKING && user.meta().protocol().combatUpdate()) {
      type = AttackNerfStrategy.HT_LIGHT;
    }
    AttackNerfStrategy finalType = type;
    Synchronizer.synchronize(user, () -> {
      AttackNerfer nerfer = user.meta().punishment().nerferOfType(finalType);
      boolean wasActive = nerfer.active();
      nerfer.activate(source);
      if (!wasActive) {
        notify(user, nerfer, checkId);
      }
    });
  }

  @Deprecated
  public void mitigateOnce(User user, AttackNerfStrategy type, Class<? extends Check> source, String checkId) {
    Synchronizer.synchronize(user, () -> {
      AttackNerfer nerfer = user.meta().punishment().nerferOfType(type);
      boolean wasActive = nerfer.active();
      nerfer.activateOnce(source);
      if (!wasActive) {
        notify(user, nerfer, checkId);
      }
    });
  }

  public void mitigateForIp(User user, AttackNerfStrategy type, long remainingMillis, boolean model) {
    if (remainingMillis < 0 || remainingMillis > TimeUnit.DAYS.toMillis(1) || (remainingMillis == 0 && !model)) {
      return;
    }
    long expires = System.currentTimeMillis() + remainingMillis;
    Synchronizer.synchronize(user, () -> {
      if (!user.hasPlayer() || !user.player().isOnline()) {
        return;
      }
      AttackNerfer nerfer = user.meta().punishment().nerferOfType(type);
      if (nerfer == null) {
        return;
      }
      if (remainingMillis == 0) {
        nerfer.clearModelMitigation();
        return;
      }
      if (user.trustFactor().atLeast(BYPASS)) {
        return;
      }
      boolean wasActive = nerfer.active();
      if (model) {
        nerfer.activateForModelUntil(expires);
      } else {
        nerfer.activateForIpUntil(expires);
      }
      if (!wasActive) {
        notify(user, nerfer, "cc");
      }
    });
  }

  public void mitigatePermanently(User user, AttackNerfStrategy type, Class<? extends Check> source, String checkId) {
    Synchronizer.synchronize(user, () -> {
      AttackNerfer nerfer = user.meta().punishment().nerferOfType(type);
      boolean wasActive = nerfer.active();
      nerfer.activatePermanently(source);
      if (!wasActive) {
        notify(user, nerfer, checkId);
      }
    });
  }

  @BukkitEventSubscription
  public void on(EntityCombustEvent event) {
    if (!(event.getEntity() instanceof Player)) {
      return;
    }
    Player player = (Player) event.getEntity();
    User user = UserRepository.userOf(player);
    AttackNerfer nerfer = user.meta().punishment().nerferOfType(AttackNerfStrategy.BURN_LONGER);
    int duration = (int) (event.getDuration() * 1.3d);
    if (!event.isCancelled() && nerfer.active() && duration > event.getDuration()) {
      Modules.correctionProcessor().apply(user, correction(nerfer, CorrectionType.BURN_EXTENSION), () -> event.setDuration(duration));
    }
  }

  private void notify(User user, AttackNerfer attackNerfer, String checkId) {
    if (!attackNerfer.active()) {
      return;
    }

    if (user.receives(MessageChannel.DEBUG_NERFS)) {
      user.sendMessage(ChatColor.RED + "[Intave] " + ChatColor.GRAY + "Applied " + attackNerfer.name() + " combat nerfer " + (attackNerfer.expiry() == Long.MAX_VALUE ? "permanently" : "for " + MathHelper.formatDouble((attackNerfer.expiry() - System.currentTimeMillis()) / 1000d, 2) + "s"));
    }

    long expiry = attackNerfer.expiry();

    String durationText;
    if (expiry == Long.MAX_VALUE) {
      durationText = "permanently";
    } else {
      durationText = "for " + MathHelper.formatDouble((expiry - System.currentTimeMillis()) / 1000d, 2) + "s";
    }

    if (IntaveControl.DEBUG_CMS) {
      user.sendMessage(ChatColor.RED + "[Intave] " + ChatColor.GRAY + "Applied " + attackNerfer.name() + " combat nerfer " + durationText);
    }

    if (IntaveControl.DEBUG_HEURISTICS) {
      user.sendMessage(ChatColor.RED + "[CM] Applied " + attackNerfer.name() + " combat nerfer on " + user.name() + " (dmc" + checkId + ") " + durationText);
    }
  }
}

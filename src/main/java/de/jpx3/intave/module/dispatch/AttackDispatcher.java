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

package de.jpx3.intave.module.dispatch;

import de.jpx3.intave.check.combat.Heuristics;
import de.jpx3.intave.check.movement.physics.environment.AttackCooldown;
import de.jpx3.intave.check.movement.physics.environment.AttackCooldown.ResetCause;
import de.jpx3.intave.check.movement.physics.update.Reduce;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.player.CooldownSubtitle;
import de.jpx3.intave.player.DamageModify;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.*;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.ItemStack;

import static de.jpx3.intave.check.movement.physics.environment.MoveMetric.ATTACK_REDUCE;
import static de.jpx3.intave.check.movement.physics.environment.MoveMetric.ENTITY_USE;
import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.packet.ListenerPriority.NORMAL;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.share.EntityUseAction.ATTACK;
import static de.jpx3.intave.share.PlayerDigAction.*;
import static de.jpx3.intave.share.PlayerHand.MAIN_HAND;
import static org.bukkit.event.entity.EntityDamageEvent.DamageModifier.BLOCKING;

public final class AttackDispatcher extends Module {
  public static boolean COMBAT_SAMPLING = true;

  @Override
  public void enable() {
    COMBAT_SAMPLING = plugin.checks().searchCheck(Heuristics.class).configuration().settings().boolBy("combat-sampling", true);
  }

  @OnReceive(stage = BEFORE, priority = NORMAL)
  public void tickAttackCooldown(User user, OncePerTick packet, PacketReceiveEvent event) {
    if (event.isCancelled() || !user.meta().movement().countsAsClientTick(packet)) return;
    MetadataBundle meta = user.meta();
    AttackCooldown attackCooldown = meta.attack().attackCooldown();
    CooldownSubtitle subtitle = meta.attack().cooldownSubtitleForTick(user);
    if (packet instanceof ClientTickEndPacket) {
      meta.movement().inactiveTick(ATTACK_REDUCE);
    }
    attackCooldown.tick(meta.inventory().playerInventory());
    if (subtitle != null) {
      subtitle.tick(user, attackCooldown.debugSummary(meta.abilities().attackSpeed(), meta.protocol().sendsClientTickEnd()));
    }
  }

  @OnReceive(stage = BEFORE)
  public void receivePlayerLoaded(User user, PlayerLoadedPacket packet) {
    user.meta().attack().attackCooldown().playerLoaded();
  }

  @OnReceive(stage = BEFORE)
  public void receiveDigAction(User user, BlockDigPacket packet, PacketReceiveEvent event) {
    if (!user.meta().protocol().hasAttackCooldown()) return;
    AttackMetadata attack = user.meta().attack();
    PlayerDigAction action = packet.action();
    if (action == START_DESTROY_BLOCK || action == STOP_DESTROY_BLOCK) {
      attack.lastDigStartOrStopPacketNumber = event.incomingPacketNumber();
    } else if (action == ABORT_DESTROY_BLOCK) {
      // Stopping a dig resets charge. Switching directly to another block also sends an abort.
      notePossibleReset(user, ResetCause.DIG_ABORT);
    } else if (action == STAB) {
      debugCooldown(user, ResetCause.STAB);
      attack.attackCooldown().reset(ResetCause.STAB);
    }
  }

  @OnReceive(stage = BEFORE)
  public void receiveSwing(User user, ArmAnimationPacket packet, PacketReceiveEvent event) {
    if (!user.meta().protocol().hasAttackCooldown() || packet.hand() != MAIN_HAND) return;
    long digNumber = user.meta().attack().lastDigStartOrStopPacketNumber;
    if (digNumber != 0 && event.incomingPacketNumber() == digNumber + 1) return;
    notePossibleReset(user, ResetCause.SWING);
  }

  @OnReceive(priority = EARLY)
  public void receiveUseEntity(User user, Cancellable cancellable, EntityUsePacket packet) {
    Player player = user.player();
    if (player.isDead()) {
      cancellable.setCancelled(true);
      return;
    }

    MetadataBundle meta = user.meta();
    AttackMetadata attackData = meta.attack();
    ConnectionMetadata connectionData = meta.connection();
    MovementMetadata movementData = meta.movement();

    int entityId = packet.entityId();
    boolean isAttacking = packet.action() == ATTACK;

    AttackCooldown attackCooldown = attackData.attackCooldown();
    boolean definitelyCharged = true;
    boolean chargeUncertain = false;
    if (meta.protocol().hasAttackCooldown()) {
      double attackSpeed = meta.abilities().attackSpeed();
      definitelyCharged = attackCooldown.definitelyCharged(attackSpeed);
      chargeUncertain = !definitelyCharged
        && (!meta.protocol().sendsClientTickEnd() || attackCooldown.possiblyCharged(attackSpeed));
    }
    if (isAttacking) {
      debugCooldown(user, ResetCause.ATTACK);
      attackCooldown.reset(ResetCause.ATTACK);
    }

    InventoryMetadata inventoryData = meta.inventory();
    ItemStack itemStack = inventoryData.heldItem();

    double f = meta.abilities().attackDamage();
    double f1 = itemStack == null ? 0 : Math.max(itemStack.getEnchantmentLevel(Enchantment.DAMAGE_ARTHROPODS), itemStack.getEnchantmentLevel(Enchantment.DAMAGE_UNDEAD));
    double itemKnockback = itemStack == null ? 0 : itemStack.getEnchantmentLevel(Enchantment.KNOCKBACK);
    boolean isSprinting = movementData.isSprinting();

    Entity entity = connectionData.entityBy(entityId);
    if (entity == null) {
      return;
    }

    int ticks = (int) entity.pendingFeedbackPackets();
    connectionData.attackDelays.occurred(ticks);

    movementData.activeTick(ENTITY_USE);
    if (isAttacking) {
      if (attackData.attackPastTicks > 10) {
        attackData.attackPastTicks = 0;
      }
      attackData.setLastAttackedEntityID(entityId);
      boolean lastActiveInTick = movementData.ticks(ATTACK_REDUCE) == 0;
      boolean forcedReduce = itemKnockback > 0
        || isSprinting && definitelyCharged;
      boolean unsureReduce = isSprinting && chargeUncertain;
      if (entity.isPlayer && (f > 0 || f1 > 0) && (forcedReduce || unsureReduce)) {
        // A successful reduction disables sprinting on the client. Only item knockback can
        // therefore produce another reduction before the next client tick.
        if (lastActiveInTick || itemKnockback > 0) {
          movementData.queueTickAmbiguousUpdate(Reduce.openEnded(
            lastActiveInTick, forcedReduce, movementData
          ));
          movementData.activeTick(ATTACK_REDUCE);
          Modules.physicsTestRecorder().recordAttackReduction(
            user, lastActiveInTick, forcedReduce
          );
        }
      }
    }
  }

  private void notePossibleReset(User user, ResetCause cause) {
    MetadataBundle meta = user.meta();
    if (meta.attack().attackCooldown().possibleReset(cause, meta.protocol().sendsClientTickEnd())) {
      debugCooldown(user, cause);
    }
  }

  private void debugCooldown(User user, ResetCause action) {
    if (!user.receives(MessageChannel.DEBUG_COOLDOWN)) return;
    MetadataBundle meta = user.meta();
    String actionLabel = "  §f⚔ §7" + action.label();
    if (!meta.protocol().hasAttackCooldown()) {
      user.sendMessage("§7No cooldown (pre-1.9)" + actionLabel);
      return;
    }
    AttackCooldown cooldown = meta.attack().attackCooldown();
    double speed = meta.abilities().attackSpeed();
    boolean sendsTickEnd = meta.protocol().sendsClientTickEnd();
    TextComponent reading = new TextComponent(TextComponent.fromLegacyText(cooldown.debugSummary(speed, sendsTickEnd) + actionLabel));
    reading.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
      TextComponent.fromLegacyText(cooldown.debugDetails(speed, sendsTickEnd))));
    user.sendRichMessage(reading);
  }

  @BukkitEventSubscription
  public void on(EntityDamageByEntityEvent event) {
    if (event.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) {
      return;
    }
    org.bukkit.entity.Entity attacked = event.getEntity();
    if (!(attacked instanceof Player)) {
      return;
    }
    Player attackedPlayer = (Player) attacked;
    User user = UserRepository.userOf(attackedPlayer);
    user.meta().attack().noteExternalAttack();
    double blockingDamageAbsorption = event.getDamage(BLOCKING);
    if (blockingDamageAbsorption < 0 && !user.meta().inventory().handActive()) {
      DamageModify.withNewDamageApplier(event, BLOCKING, current -> -0d);
    }
  }
}

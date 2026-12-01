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

import de.jpx3.intave.adapter.MinecraftVersions;
import de.jpx3.intave.check.combat.Heuristics;
import de.jpx3.intave.check.movement.physics.environment.AttackCooldown;
import de.jpx3.intave.check.movement.physics.update.Reduce;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.player.DamageModify;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.*;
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
import static de.jpx3.intave.share.PlayerDigAction.ABORT_DESTROY_BLOCK;
import static de.jpx3.intave.share.PlayerDigAction.STAB;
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
    attackCooldown.observeHeldItem(meta.inventory().heldItem());
    attackCooldown.tick();
    if (packet instanceof ClientTickEndPacket) {
      meta.movement().inactiveTick(ATTACK_REDUCE);
    }
  }

  @OnReceive(stage = BEFORE)
  public void receiveSwing(User user, ArmAnimationPacket packet) {
    if (user.meta().protocol().hasAttackCooldown() && packet.hand() == MAIN_HAND) {
      // An air miss resets charge. A swing for a block or interaction can look identical.
      user.meta().attack().attackCooldown().possibleReset();
    }
  }

  @OnReceive(stage = BEFORE)
  public void receiveDigAction(User user, BlockDigPacket packet) {
    if (!user.meta().protocol().hasAttackCooldown()) return;
    if (packet.action() == ABORT_DESTROY_BLOCK) {
      // Stopping a dig resets charge. Switching directly to another block also sends an abort.
      user.meta().attack().attackCooldown().possibleReset();
    } else if (packet.action() == STAB) {
      user.meta().attack().attackCooldown().reset();
    }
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
    double attackSpeed = MinecraftVersions.VER1_9_0.below()
      ? 20.0D
      : meta.abilities().attributeValue("generic.attackSpeed");
    boolean definitelyCharged = !meta.protocol().hasAttackCooldown()
      || attackCooldown.definitelyCharged(attackSpeed);
    boolean chargeUncertain = !definitelyCharged
      && (!meta.protocol().sendsClientTickEnd() || attackCooldown.possiblyCharged(attackSpeed));
    if (isAttacking) {
      attackCooldown.reset();
    }

    InventoryMetadata inventoryData = meta.inventory();
    ItemStack itemStack = inventoryData.heldItem();

    double f = user.meta().abilities().attributeValue("generic.attackDamage");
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

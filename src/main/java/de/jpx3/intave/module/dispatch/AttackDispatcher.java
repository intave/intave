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

import de.jpx3.intave.check.combat.Killaura;
import de.jpx3.intave.check.movement.environment.AttackCooldown;
import de.jpx3.intave.check.movement.environment.AttackCooldownResetCause;
import de.jpx3.intave.check.movement.update.Reduce;
import de.jpx3.intave.item.ItemEnchantments;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.contract.immutable.*;
import de.jpx3.intave.packet.event.PacketReceiveEvent;
import de.jpx3.intave.player.CooldownSubtitle;
import de.jpx3.intave.player.DamageModify;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.*;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;

import static de.jpx3.intave.check.movement.environment.MoveMetric.ATTACK_REDUCE;
import static de.jpx3.intave.check.movement.environment.MoveMetric.ENTITY_USE;
import static de.jpx3.intave.packet.ListenerPriority.EARLY;
import static de.jpx3.intave.packet.ListenerPriority.NORMAL;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.share.EntityUseAction.ATTACK;
import static de.jpx3.intave.share.PlayerDigAction.*;
import static de.jpx3.intave.share.PlayerHand.MAIN_HAND;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_11;
import static org.bukkit.event.entity.EntityDamageEvent.DamageModifier.BLOCKING;

public final class AttackDispatcher extends Module {
  private static final Correction INVALID_BLOCKING = Correction.builderFor(Killaura.class)
    .withType(CorrectionType.DAMAGE_INCREASE)
    .withReason("inactive_blocking")
    .build();

  private static final MinecraftKey SHARPNESS = MinecraftKey.withDefaultNamespace("sharpness");
  private static final MinecraftKey KNOCKBACK = MinecraftKey.withDefaultNamespace("knockback");
  public static boolean COMBAT_SAMPLING = true;

  @Override
  public void enable() {
    COMBAT_SAMPLING = plugin.checks().searchCheck(Killaura.class).configuration().settings().boolBy("combat-sampling", true);
  }

  @OnReceive(stage = BEFORE, priority = NORMAL)
  public void tickAttackCooldown(User user, OncePerTick packet, PacketReceiveEvent event) {
    if (event.isCancelled() || !user.meta().movement().countsAsClientTick(packet)) {
	    return;
    }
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
    if (!user.meta().protocol().hasAttackCooldown()) {
	    return;
    }
    AttackMetadata attack = user.meta().attack();
    PlayerDigAction action = packet.action();
    if (action == START_DESTROY_BLOCK || action == STOP_DESTROY_BLOCK) {
      attack.lastDigStartOrStopPacketNumber = event.incomingPacketNumber();
    } else if (action == ABORT_DESTROY_BLOCK) {
      // Stopping a dig resets charge. Switching directly to another block also sends an abort.
      notePossibleReset(user, AttackCooldownResetCause.DIG_ABORT);
    } else if (action == STAB) {
      debugCooldown(user, AttackCooldownResetCause.STAB);
      attack.attackCooldown().stab(user.meta().abilities().attackSpeed());
    }
  }

  @OnReceive(stage = BEFORE)
  public void receiveSwing(User user, ArmSwing packet, PacketReceiveEvent event) {
    if (!user.meta().protocol().hasAttackCooldown() || packet.hand() != MAIN_HAND) {
	    return;
    }
    long digNumber = user.meta().attack().lastDigStartOrStopPacketNumber;
    if (digNumber != 0 && event.incomingPacketNumber() == digNumber + 1) {
	    return;
    }
    notePossibleReset(user, AttackCooldownResetCause.SWING);
  }

  @OnReceive(priority = EARLY)
  public void receiveUseEntity(User user, Cancellable cancellable, EntityInteraction packet) {
    if (user.isDeadOnServer()) {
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
      debugCooldown(user, AttackCooldownResetCause.ATTACK);
      attackCooldown.reset(AttackCooldownResetCause.ATTACK);
    }

    Entity entity = connectionData.clientEntityById(entityId);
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
      if (entity.isPlayer) {
        queueAttackReduction(user, definitelyCharged, chargeUncertain);
      }
    }
  }

  private void queueAttackReduction(User user, boolean definitelyCharged, boolean chargeUncertain) {
    MetadataBundle meta = user.meta();
    MovementMetadata movement = meta.movement();
    boolean canDamage = (float) meta.abilities().attackDamage() > 0.0F;
    boolean unknownHand = false;
    boolean knockbackWithoutSprint;
    if (user.protocolVersion() >= VER_1_21) {
      // Since 1.21, LivingEntity.getKnockback applies enchantments only on the server.
      // The attacking client sees its attack knockback attribute and the charged sprint bonus.
      float knockback = (float) meta.abilities().attackKnockback();
      if (user.protocolVersion() >= VER_1_21_11) {
        knockback /= 2.0F;
      }
      knockbackWithoutSprint = knockback > 0.0F;
    } else {
      ItemEnchantments hand = meta.inventory().playerInventory().mainHandEnchantments();
      unknownHand = hand == null;
      canDamage = canDamage || hand != null && hand.enchantmentLevel(SHARPNESS) > 0;
      knockbackWithoutSprint = hand != null && hand.enchantmentLevel(KNOCKBACK) > 0;
    }

    // Applying a sprint reduction clears sprinting until the next client tick.
    boolean first = movement.ticks(ATTACK_REDUCE) == 0;
    boolean sprinting = first && movement.sprintingAtAttack();
    boolean mandatory = canDamage && (knockbackWithoutSprint || sprinting && definitelyCharged);
    boolean possible = unknownHand || canDamage && sprinting && chargeUncertain;
    if (!mandatory && !possible) {
      return;
    }
    movement.queueTickAmbiguousUpdate(Reduce.openEnded(first, mandatory, movement));
    movement.activeTick(ATTACK_REDUCE);
    Modules.physicsTestRecorder().recordAttackReduction(user, first, mandatory);
  }

  private void notePossibleReset(User user, AttackCooldownResetCause cause) {
    MetadataBundle meta = user.meta();
    if (meta.attack().attackCooldown().possibleReset(cause, meta.protocol().sendsClientTickEnd())) {
      debugCooldown(user, cause);
    }
  }

  private void debugCooldown(User user, AttackCooldownResetCause action) {
    if (!user.receives(MessageChannel.DEBUG_COOLDOWN)) {
	    return;
    }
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
    if (!event.isCancelled() && blockingDamageAbsorption < 0 && !user.meta().inventory().handActive()) {
      Modules.correctionProcessor().apply(user, INVALID_BLOCKING,
        () -> DamageModify.withNewDamageApplier(event, BLOCKING, current -> -0d));
    }
  }
}

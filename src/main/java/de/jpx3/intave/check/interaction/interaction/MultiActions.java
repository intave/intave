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

package de.jpx3.intave.check.interaction.interaction;

import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.check.CheckPart;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.check.movement.Movement;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.BlockDigPacket;
import de.jpx3.intave.packet.contract.immutable.EntityInteraction;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.EntityUseAction;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.InventoryMetadata;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;

import static de.jpx3.intave.packet.ListenerPriority.FIRST;
import static de.jpx3.intave.share.PlayerDigAction.*;

public final class MultiActions extends CheckPart<Interaction> {
  private static final Correction DENY_ATTACK = Correction.builderFor(Movement.class)
    .withType(CorrectionType.ATTACK_PREVENTION)
    .withReason("movement_restriction")
    .build();
  private static final Correction DENY_PLACEMENT = Correction.builderFor(Movement.class)
    .withType(CorrectionType.BLOCK_PLACEMENT_PREVENTION)
    .withReason("movement_restriction")
    .build();

  public MultiActions(Interaction parentCheck) {
    super(parentCheck);
  }

  @Override
  public boolean enabled() {
    // Movement restrictions still apply when interaction conflict checks are disabled.
    return true;
  }

  private long activeRestriction(User user) {
    long deadline = user.meta().violationLevel().denyPlacementAndAttacksUntilNanos;
    return deadline != 0 && System.nanoTime() - deadline < 0 ? deadline : 0;
  }

  // Vanilla processes attacks before starting item use. Check the hand at the
  // action itself so an attack followed by use in the same tick remains legal.
  @OnReceive(priority = FIRST)
  public void receiveAttack(User user, Cancellable cancellable, EntityInteraction packet) {
    if (packet.action() == EntityUseAction.ATTACK) {
      checkAttack(user, cancellable, packet.entityId());
    }
  }

  @OnReceive(priority = FIRST)
  public void receiveDig(User user, Cancellable cancellable, BlockDigPacket packet) {
    PlayerDigAction action = packet.action();
    if (action == STAB) {
      checkAttack(user, cancellable, Vetoes.SERVER_SELECTED_TARGET);
      return;
    }
    if (action != START_DESTROY_BLOCK && action != STOP_DESTROY_BLOCK && action != CHANGE_DESTROY_DIRECTION) {
      return;
    }
    BlockPosition target = packet.blockPosition();
    if (target == null || !usingItem(user)) {
      return;
    }
    String detail = user.meta().inventory().activeItemType() + " " + action;
    Correction correction = Conflict.BREAKING_WHILE_USING.correction(detail);
    boolean prevented = Modules.correctionProcessor().apply(user, correction, () -> cancellable.setCancelled(true));
    Conflict.BREAKING_WHILE_USING.report(user, detail, prevented);
    if (!prevented) {
      return;
    }
    // Direction changes carry no prediction, even when the sequence field is present.
    if (action != CHANGE_DESTROY_DIRECTION) {
      packet.sequenceNumber().ifPresent(sequence -> parentCheck().acknowledgeBlockChange(user, sequence));
      if (user.meta().connection().refreshBlockRatelimit.tryAcquire()) {
        parentCheck().refreshAfterCancelledBreak(user, target);
        return;
      }
    }
    user.refreshInventory();
  }

  private void checkAttack(User user, Cancellable cancellable, int entityId) {
    long deadline = activeRestriction(user);
    if (deadline != 0) {
      if (!cancellable.isCancelled()
        && !Modules.correctionProcessor().apply(user, DENY_ATTACK, () -> cancellable.setCancelled(true))) {
        parentCheck().vetoes(user).allowAttack(deadline, entityId);
      }
      return;
    }
    if (!usingItem(user)) {
      return;
    }
    InventoryMetadata inventory = user.meta().inventory();
    String detail = inventory.activeItemType() + " in " + inventory.activeHand();
    Correction correction = Conflict.ATTACKING_WHILE_USING.correction(detail);
    boolean prevented = Modules.correctionProcessor().apply(user, correction, () -> cancellable.setCancelled(true));
    Conflict.ATTACKING_WHILE_USING.report(user, detail, prevented);
    if (prevented) {
      user.refreshInventory();
    }
  }

  // An attack held for a reach check can reach the server after the movement flag.
  @BukkitEventSubscription(priority = EventPriority.LOWEST)
  public void preventAttackDamage(EntityDamageByEntityEvent event) {
    DamageCause cause = event.getCause();
    if (cause != DamageCause.ENTITY_ATTACK && !cause.name().equals("ENTITY_SWEEP_ATTACK")) {
      return;
    }
    if (event.getDamager() instanceof Player) {
      User user = userOf((Player) event.getDamager());
      long deadline = activeRestriction(user);
      if (deadline != 0 && !parentCheck().vetoes(user).consumeAttack(deadline, event) && !event.isCancelled()) {
        Modules.correctionProcessor().apply(user, DENY_ATTACK, () -> event.setCancelled(true));
      }
    }
  }

  public boolean cancelInvalidPlacement(User user, Cancellable cancellable, BlockInteraction interaction) {
    if (cancellable.isCancelled() || interaction.type() != InteractionType.PLACE) {
      return false;
    }
    long deadline = activeRestriction(user);
    if (deadline != 0) {
      boolean prevented = parentCheck().cancelPlacement(user, cancellable, interaction, DENY_PLACEMENT);
      if (!prevented) {
        parentCheck().vetoes(user).allowPlacement(deadline, interaction.targetBlock());
      }
      return prevented;
    }
    if (exempt(user)
      || user.meta().abilities().inGameModeIncludePending(GameMode.CREATIVE)
      || !parentCheck().isBreakingBlock(user)) {
      return false;
    }
    String detail = interaction.itemTypeInHand() + " in " + interaction.hand();
    Correction correction = Conflict.PLACING_WHILE_BREAKING.correction(detail);
    boolean prevented = parentCheck().cancelPlacement(user, cancellable, interaction, correction);
    Conflict.PLACING_WHILE_BREAKING.report(user, detail, prevented);
    return prevented;
  }

  // Sneaking against a clickable block can look like ordinary item use on the wire.
  @BukkitEventSubscription(priority = EventPriority.LOWEST)
  public void preventPlacement(BlockPlaceEvent event) {
    User user = userOf(event.getPlayer());
    long deadline = activeRestriction(user);
    if (deadline != 0 && !parentCheck().vetoes(user).consumePlacement(deadline, event) && !event.isCancelled()) {
      Modules.correctionProcessor().apply(user, DENY_PLACEMENT, () -> event.setCancelled(true));
    }
  }

  // Packet checks and Bukkit fallbacks run on different threads. A veto only covers
  // one matching action under the same restriction. Some packets never reach Bukkit.
  public static final class Vetoes {
    private static final int SERVER_SELECTED_TARGET = -1;
    private static final int MAX_PENDING = 32;
    private final Deque<Integer> attacks = new ArrayDeque<>();
    private final Deque<BlockPosition> placements = new ArrayDeque<>();
    private long restriction;

    public synchronized void clear() {
      attacks.clear();
      placements.clear();
    }

    private void begin(long deadline) {
      if (restriction != deadline) {
        clear();
        restriction = deadline;
      }
    }

    private synchronized void allowAttack(long deadline, int entityId) {
      begin(deadline);
      if (attacks.size() == MAX_PENDING) {
        attacks.removeFirst();
      }
      attacks.addLast(entityId);
    }

    private synchronized boolean consumeAttack(long deadline, EntityDamageByEntityEvent event) {
      return restriction == deadline && !attacks.isEmpty()
        && (attacks.remove(event.getEntity().getEntityId()) || attacks.remove(SERVER_SELECTED_TARGET));
    }

    private synchronized void allowPlacement(long deadline, BlockPosition target) {
      begin(deadline);
      if (placements.size() == MAX_PENDING) {
        placements.removeFirst();
      }
      placements.addLast(target);
    }

    private synchronized boolean consumePlacement(long deadline, BlockPlaceEvent event) {
      if (restriction != deadline || placements.isEmpty()) {
        return false;
      }
      return consumeBlock(event.getBlockAgainst()) || consumeBlock(event.getBlockPlaced());
    }

    private boolean consumeBlock(Block block) {
      return block != null && placements.remove(new BlockPosition(block.getLocation()));
    }
  }

  private boolean usingItem(User user) {
    InventoryMetadata inventory = user.meta().inventory();
    if (!inventory.handActive() || exempt(user)) {
      return false;
    }
    // Completion or refusal can reach the client before its feedback comes back.
    long use = inventory.activeItemUseSequence();
    return inventory.serverCompletedItemUseSequence() != use && inventory.serverRefusedItemUseSequence() != use;
  }

  private boolean exempt(User user) {
    return !parentCheck().enabled() || user.trustFactor() == TrustFactor.BYPASS
      || user.meta().abilities().ignoringMovementPackets() || user.isDead() || user.isDeadOnServer();
  }

  enum Conflict {
    ATTACKING_WHILE_USING("violation.attackWhileUsing", CorrectionType.ATTACK_PREVENTION),
    BREAKING_WHILE_USING("violation.breakWhileUsing", CorrectionType.BLOCK_BREAK_PREVENTION),
    PLACING_WHILE_BREAKING("violation.placeWhileBreaking", CorrectionType.BLOCK_PLACEMENT_PREVENTION);

    private final String messageKey;
    private final CorrectionType correctionType;
    private final String reason = name().toLowerCase(Locale.ROOT);
    private final String type = reason.replace('_', ' ');

    Conflict(String messageKey, CorrectionType correctionType) {
      this.messageKey = messageKey;
      this.correctionType = correctionType;
    }

    private Correction correction(String detail) {
      return Correction.builderFor(Interaction.class)
        .withType(correctionType)
        .withReason(reason)
        .withDetails(detail)
        .build();
    }

    private void report(User user, String detail, boolean prevented) {
      if (prevented) {
        Material released = user.meta().inventory().resetActiveHand();
        if (released != null) {
          user.sendItemRelease(released);
        }
      }
      Modules.violationProcessor().processViolation(buildViolation(user, detail));
    }

    Violation buildViolation(User user, String detail) {
      return Violation.builderFor(Interaction.class)
        .forUser(user)
        .withTranslatedMessage(messageKey)
        .withDetails(detail)
        .addGranular("type", type)
        .withVL(5)
        .build();
    }
  }
}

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

import de.jpx3.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.check.CheckPart;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.module.Modules;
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
import org.bukkit.Material;

import java.util.Locale;

import static de.jpx3.intave.packet.ListenerPriority.FIRST;
import static de.jpx3.intave.share.PlayerDigAction.*;

public final class MultiActions extends CheckPart<Interaction> {
  public MultiActions(Interaction parentCheck) {
    super(parentCheck);
  }

  // Vanilla processes attacks before starting item use. Check the hand at the
  // action itself so an attack followed by use in the same tick remains legal.
  @OnReceive(priority = FIRST)
  public void receiveAttack(User user, Cancellable cancellable, EntityInteraction packet) {
    if (packet.action() == EntityUseAction.ATTACK) {
      checkAttack(user, cancellable);
    }
  }

  @OnReceive(priority = FIRST)
  public void receiveDig(User user, Cancellable cancellable, BlockDigPacket packet) {
    PlayerDigAction action = packet.action();
    if (action == STAB) {
      checkAttack(user, cancellable);
      return;
    }
    if (action != START_DESTROY_BLOCK && action != STOP_DESTROY_BLOCK && action != CHANGE_DESTROY_DIRECTION) {
      return;
    }
    BlockPosition target = packet.blockPosition();
    if (target == null || !usingItem(user)) {
      return;
    }
    cancellable.setCancelled(true);
    Conflict.BREAKING_WHILE_USING.report(user, user.meta().inventory().activeItemType() + " " + action);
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

  private void checkAttack(User user, Cancellable cancellable) {
    if (!usingItem(user)) {
      return;
    }
    cancellable.setCancelled(true);
    InventoryMetadata inventory = user.meta().inventory();
    Conflict.ATTACKING_WHILE_USING.report(user, inventory.activeItemType() + " in " + inventory.activeHand());
    user.refreshInventory();
  }

  public boolean cancelInvalidPlacement(User user, Cancellable cancellable, BlockInteraction interaction) {
    if (interaction.type() != InteractionType.PLACE || !enabled() || exempt(user)
      || user.meta().abilities().inGameModeIncludePending(GameMode.CREATIVE)
      || !parentCheck().isBreakingBlock(user)) {
      return false;
    }
    parentCheck().cancelPlacement(user, cancellable, interaction);
    Conflict.PLACING_WHILE_BREAKING.report(user, interaction.itemTypeInHand() + " in " + interaction.hand());
    return true;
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
    return user.trustFactor() == TrustFactor.BYPASS || user.meta().abilities().ignoringMovementPackets()
      || user.isDead() || user.isDeadOnServer();
  }

  enum Conflict {
    ATTACKING_WHILE_USING("violation.attackWhileUsing"),
    BREAKING_WHILE_USING("violation.breakWhileUsing"),
    PLACING_WHILE_BREAKING("violation.placeWhileBreaking");

    private final String messageKey;
    private final String type = name().toLowerCase(Locale.ROOT).replace('_', ' ');

    Conflict(String messageKey) {
      this.messageKey = messageKey;
    }

    private void report(User user, String detail) {
      Material released = user.meta().inventory().resetActiveHand();
      if (released != null) user.sendItemRelease(released);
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

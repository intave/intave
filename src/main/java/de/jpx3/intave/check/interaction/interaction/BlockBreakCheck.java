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

package de.jpx3.intave.check.interaction.interaction;

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.block.mining.MiningSpeed;
import de.jpx3.intave.check.CheckPart;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.packet.contract.immutable.BlockDigPacket;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.share.PlayerHand;
import de.jpx3.intave.user.User;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import static de.jpx3.intave.check.interaction.interaction.InteractionType.BREAK;
import static de.jpx3.intave.check.interaction.interaction.InteractionType.START_BREAK;
import static de.jpx3.intave.share.PlayerDigAction.*;

public final class BlockBreakCheck extends CheckPart<Interaction> {
  private static final Correction CREATIVE_SWORD = Correction.builderFor(Interaction.class)
    .withType(CorrectionType.BLOCK_BREAK_PREVENTION)
    .withReason("creative_sword")
    .build();

  public BlockBreakCheck(Interaction interaction) {
    super(interaction);
  }

  public boolean isBlockAction(PlayerDigAction action) {
    return action == START_DESTROY_BLOCK || action == STOP_DESTROY_BLOCK || action == ABORT_DESTROY_BLOCK;
  }

  // The client stops mining without sending an abort when the target disappears.
  public boolean targetDisappeared(User user, BlockPosition target) {
    if (!user.canInspectBlockTarget(target)) {
      return true;
    }
    Material type = user.blockCache().typeAt(target);
    return type == Material.AIR || type.name().equals("CAVE_AIR") || type.name().equals("VOID_AIR");
  }

  public BlockInteraction prepare(User user, Cancellable cancellable, BlockDigPacket packet, Interaction.InteractionMeta meta) {
    PlayerDigAction action = packet.action();
    if (action == null) {
      return null;
    }

    ItemStack heldItem = user.meta().inventory().playerInventory().interactionItem(PlayerHand.MAIN_HAND);
    boolean creative = user.meta().abilities().inGameMode(GameMode.CREATIVE);
    boolean blockAction = isBlockAction(action);
    if (blockAction && creative && heldItem != null && heldItem.vanillaSword()) {
      if (parentCheck().raytraceEnabled()) {
        Violation violation = Violation.builderFor(Interaction.class)
          .forUser(user)
          .withVL(0)
          .withTranslatedMessage("violation.blockBreak")
          .withDetails("sword in creative mode")
          .build();
        Modules.violationProcessor().processViolation(violation);
      }
      Modules.correctionProcessor().apply(user, CREATIVE_SWORD, () -> cancellable.setCancelled(true));
      return null;
    }

    BlockPosition target = packet.blockPosition();
    Direction direction = packet.direction();
    int face = direction == null ? 0 : direction.getIndex();
    // Drop and release packets share the dig contract. The origin is a real target for mining.
    if (!blockAction && BlockPosition.ORIGIN.equals(target)) {
      if (face == 0 || (user.meta().protocol().isPreMinecraft8() && direction == Direction.SOUTH && action == RELEASE_USE_ITEM)) {
        return null;
      }
    }
    if (!user.canInspectBlockTarget(target)) {
      if (blockAction) {
        packet.sequenceNumber().ifPresent(value -> parentCheck().acknowledgeBlockChange(user, value));
        cancellable.setCancelled(true);
      }
      return null;
    }

    Player player = user.player();
    Material itemType = heldItem == null ? Material.AIR : heldItem.bukkitMaterial().orElse(Material.AIR);
    float damage = MiningSpeed.damage(user, target);
    // Unknown damage includes digs in air. Keep their strict raytrace handling without predicting removal.
    InteractionType type = damage < 1.0f && !creative && action != STOP_DESTROY_BLOCK ? START_BREAK : BREAK;
    if (IntaveControl.DEBUG_INTERACTION) {
      user.sendMessage(type + "@" + user.blockCache().typeAt(target) + "/" + damage + " " + itemType + " " + action);
    }
    BlockInteraction interaction = new BlockInteraction(
      meta.nextInteractionId++, null, player.getWorld(), player, target, face, type,
      itemType, heldItem, PlayerHand.MAIN_HAND, action,
      Float.NaN, Float.NaN, Float.NaN, packet.sequenceNumber().orElse(-1)
    );
    if (action == START_DESTROY_BLOCK && (creative || damage >= 1.0f)) {
      interaction.allowBreakPrediction();
    }
    return interaction;
  }

  @Nullable Violation.Builder violationForMiss(
    User user, RaytraceEvaluation trace, boolean lookingAtTarget, String targetName, @Nullable String hitName
  ) {
    boolean slowBlock = MiningSpeed.damage(user, trace.origin().targetBlock()) < 0.8;
    String reason;
    double vl;
    if (hitName == null) {
      reason = "looking in air";
      vl = slowBlock ? 20 : 5;
    } else if (trace.positionMismatch()) {
      reason = "but looking at " + hitName + " block";
      vl = slowBlock ? 20 : 5;
    } else if (trace.wrongBlockFace()) {
      reason = "invalid block face";
      vl = slowBlock ? 20 : 15;
    } else {
      return null;
    }
    if (lookingAtTarget) {
      vl *= trustFactorSetting("k-multiplier", user) / 100d;
    }
    if (vl < 0.1) return null;
    return Violation.builderFor(Interaction.class).forUser(user)
      .withTranslatedMessage("violation.break")
      .withDetails(targetName + " block, " + reason)
      .withVL(vl);
  }
}

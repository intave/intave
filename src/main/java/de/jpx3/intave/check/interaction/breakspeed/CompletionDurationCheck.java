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

package de.jpx3.intave.check.interaction.breakspeed;

import de.jpx3.intave.block.access.BlockInteractionAccess;
import de.jpx3.intave.check.MetaCheckPart;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.module.violation.ViolationContext;
import de.jpx3.intave.module.violation.ViolationProcessor;
import de.jpx3.intave.packet.contract.immutable.OncePerTick;
import de.jpx3.intave.reflect.access.ReflectiveEntityAccess;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.inventory.ItemStack;

import static de.jpx3.intave.packet.ListenerPriority.NORMAL;
import static de.jpx3.intave.packet.ListenerStage.AFTER;

public final class CompletionDurationCheck extends MetaCheckPart<Interaction, CompletionDurationCheck.BreakSpeedFinishMeta> {
  public CompletionDurationCheck(Interaction parentCheck) {
    super(parentCheck, BreakSpeedFinishMeta.class);
  }

  @OnReceive(stage = AFTER, priority = NORMAL)
  public void tickUpdate(User user, OncePerTick packet) {
    if (!user.meta().movement().countsAsClientTick(packet)) {
      return;
    }
    BreakSpeedFinishMeta meta = metaOf(user);
    if (meta.balance > 0) {
      meta.balance -= 0.005;
    }
  }

  void receiveBlockAction(User user, Cancellable cancellable, PlayerDigAction digType, BlockPosition blockPosition) {
    if (blockPosition == null) return;
    BreakSpeedFinishMeta meta = metaOf(user);
    Player player = user.player();
    ItemStack heldItem = user.meta().inventory().heldItem();

    switch (digType) {
      case START_DESTROY_BLOCK: {
        float blockDamage = BlockInteractionAccess.blockDamage(player, heldItem, blockPosition);
        meta.breakProcess = true;
        meta.breakProcessStartTime = System.currentTimeMillis();
        meta.curBlockDamageMP = blockDamage;
        meta.targetBlockPosition = blockPosition;
        meta.maximumBlockDamage = blockDamage;
        break;
      }
      case STOP_DESTROY_BLOCK: {
        BlockPosition target = meta.targetBlockPosition;
        if (target == null) return;

        long requiredDuration = resolveMillisecondsOf(resolveBlockDamageOnGround(player, heldItem, target));
        long actualDuration = System.currentTimeMillis() - meta.breakProcessStartTime;
        long exceeded = Math.max(0, requiredDuration - actualDuration);

        if (exceeded > 100 && meta.balance++ >= 2) {
          String message = "broke block too quickly";
          String details = MathHelper.formatDouble(exceeded / 50d, 2) + " ticks faster than expected";
          ViolationProcessor violationProcessor = Modules.violationProcessor();
          Violation violation = Violation.builderFor(Interaction.class)
            .withCustomThreshold("break-speed.thresholds")
            .forUser(user).withMessage(message).withDetails(details)
            .withVL(10).build();
          ViolationContext violationContext = violationProcessor.processViolation(violation);
          if (violationContext.shouldCounterThreat()) {
            cancellable.setCancelled(true);
            parentCheck().refreshAfterCancelledBreak(user, target);
          }
        }
        // A completed break clears the active target just like an abort.
      }
      case ABORT_DESTROY_BLOCK:
        meta.breakProcessStartTime = System.currentTimeMillis();
        meta.curBlockDamageMP = 0f;
        meta.targetBlockPosition = null;
        meta.breakProcess = false;
        meta.maximumBlockDamage = Float.MIN_VALUE;
    }
  }

  private long resolveMillisecondsOf(float blockDamage) {
    if (blockDamage == 0) {
      return 0;
    }
    long time = 0;
    float curBlockDamageMP = 0f;
    int iterationCountdown = 100;
    while (curBlockDamageMP < 1f) {
      curBlockDamageMP += blockDamage;
      time += 50;
      if (--iterationCountdown < 0) {
        break;
      }
    }
    return time;
  }

  private float resolveBlockDamageOnGround(
    Player player,
    ItemStack itemInHand,
    BlockPosition blockPosition
  ) {
    boolean onGroundBefore = ReflectiveEntityAccess.onGround(player);
    ReflectiveEntityAccess.setOnGround(player, true);
    try {
      return BlockInteractionAccess.blockDamage(player, itemInHand, blockPosition);
    } finally {
      ReflectiveEntityAccess.setOnGround(player, onGroundBefore);
    }
  }

  public static final class BreakSpeedFinishMeta extends CheckCustomMetadata {
    public BlockPosition targetBlockPosition;
    public float curBlockDamageMP = 0f;
    public float maximumBlockDamage;
    /*
    breakProcess won't be set to false if a player is stop breaking a block (only when destroying a block),
    So isBreakingBlock is a boolean which determines if the player is breaking a block and is false when he stops breaking.
     */
    public boolean breakProcess;
    public long breakProcessStartTime;
    public double balance;
  }
}

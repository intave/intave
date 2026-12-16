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
import de.jpx3.intave.packet.contract.immutable.ClientTickEndPacket;
import de.jpx3.intave.packet.contract.immutable.OncePerTick;
import de.jpx3.intave.player.effect.Effect;
import de.jpx3.intave.reflect.access.ReflectiveEntityAccess;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.inventory.ItemStack;

import java.util.function.LongSupplier;

import static de.jpx3.intave.packet.ListenerPriority.NORMAL;
import static de.jpx3.intave.packet.ListenerStage.AFTER;

public final class CompletionDurationCheck extends MetaCheckPart<Interaction, CompletionDurationCheck.BreakSpeedFinishMeta> {
  // Match the ten-tick catch-up limit used by PlayerTime.
  private static final long MAX_START_DELAY_MILLIS = 10 * 50L;
  private static final MinecraftKey HASTE = MinecraftKey.withDefaultNamespace("haste");
  private final LongSupplier millis;

  public CompletionDurationCheck(Interaction parentCheck) {
    this(parentCheck, System::currentTimeMillis);
  }

  CompletionDurationCheck(Interaction parentCheck, LongSupplier millis) {
    super(parentCheck, BreakSpeedFinishMeta.class);
    this.millis = millis;
  }

  @OnReceive(stage = AFTER, priority = NORMAL)
  public void tickUpdate(User user, OncePerTick packet) {
    if (!user.meta().movement().countsAsClientTick(packet)) {
      return;
    }
    BreakSpeedFinishMeta meta = metaOf(user);
    if (packet instanceof ClientTickEndPacket) {
      meta.lastTickEndMillis = millis.getAsLong();
      if (meta.breakProcess) {
        meta.breakTickEnds++;
        if (meta.startHaste.level() > 0 && user.meta().abilities().potions().get(HASTE) == meta.startHaste) {
          meta.hasteTicks++;
        }
      }
    }
    if (meta.balance > 0) {
      meta.balance -= 0.005;
    }
  }

  /** Returns the expected damage ticks for a completed break, or zero without a duration estimate. */
  int receiveBlockAction(User user, Cancellable cancellable, PlayerDigAction digType, BlockPosition blockPosition) {
    if (blockPosition == null) return 0;
    BreakSpeedFinishMeta meta = metaOf(user);
    Player player = user.player();
    ItemStack heldItem = user.meta().inventory().heldItem();
    int requiredTicks = 0;

    switch (digType) {
      case START_DESTROY_BLOCK: {
        float blockDamage = BlockInteractionAccess.blockDamage(player, heldItem, blockPosition);
        meta.breakProcess = true;
        meta.breakProcessStartTime = millis.getAsLong();
        meta.breakTickEnds = 0;
        // A delayed START can arrive with several queued ticks. Only the gap beyond
        // one normal interval since the preceding explicit tick can explain that delay.
        meta.startDelayMillis = meta.lastTickEndMillis == 0 ? 0
          : MathHelper.minmax(0L, meta.breakProcessStartTime - meta.lastTickEndMillis - 50L, MAX_START_DELAY_MILLIS);
        meta.curBlockDamageMP = blockDamage;
        meta.targetBlockPosition = blockPosition;
        meta.startHaste = user.meta().abilities().potions().get(HASTE);
        meta.hasteTicks = 0;
        break;
      }
      case STOP_DESTROY_BLOCK: {
        BlockPosition target = meta.targetBlockPosition;
        if (target == null) return 0;

        float damage = resolveBlockDamageOnGround(player, heldItem, target);
        // Haste can expire during a held attack. Preserve only damage earned while
        // the original effect was active, capped at its vanilla speed multiplier.
        int hasteTicks = target.equals(blockPosition) && !user.meta().abilities().potions().has(HASTE)
          ? meta.hasteTicks : 0;
        float boosted = Math.min(meta.curBlockDamageMP, damage * (1f + 0.2f * meta.startHaste.level()));
        requiredTicks = resolveDamageTicks(damage, Math.max(damage, boosted), hasteTicks);
        long requiredDuration = requiredTicks * 50L;
        long actualDuration = millis.getAsLong() - meta.breakProcessStartTime;
        // STOP precedes the final tick end. The matching break must still have
        // enough client ticks to deal all the damage, regardless of the delay.
        if (meta.breakTickEnds + 1 >= requiredTicks && target.equals(blockPosition)) {
          actualDuration += meta.startDelayMillis;
        }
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
        meta.breakProcessStartTime = millis.getAsLong();
        meta.curBlockDamageMP = 0f;
        meta.targetBlockPosition = null;
        meta.breakProcess = false;
        meta.startHaste = Effect.empty();
    }
    return requiredTicks;
  }

  private int resolveDamageTicks(float blockDamage, float boostedDamage, int hasteTicks) {
    if (blockDamage == 0) {
      return 0;
    }
    int ticks = 0;
    float curBlockDamageMP = 0f;
    while (curBlockDamageMP < 1f && ticks < 101) {
      curBlockDamageMP += ticks < hasteTicks ? boostedDamage : blockDamage;
      ticks++;
    }
    return ticks;
  }

  private float resolveBlockDamageOnGround(
    Player player,
    ItemStack itemInHand,
    BlockPosition blockPosition
  ) {
    if (player.isOnGround()) {
      return BlockInteractionAccess.blockDamage(player, itemInHand, blockPosition);
    }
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
    private Effect startHaste = Effect.empty();
    private int hasteTicks;
    /*
    breakProcess won't be set to false if a player is stop breaking a block (only when destroying a block),
    So isBreakingBlock is a boolean which determines if the player is breaking a block and is false when he stops breaking.
     */
    public boolean breakProcess;
    public long breakProcessStartTime;
    private long lastTickEndMillis;
    private long startDelayMillis;
    private int breakTickEnds;
    public double balance;
  }
}

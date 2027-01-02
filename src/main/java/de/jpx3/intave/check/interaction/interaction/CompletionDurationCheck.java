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

import de.jpx3.intave.block.mining.MiningSpeed;
import de.jpx3.intave.check.MetaCheckPart;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.module.violation.ViolationContext;
import de.jpx3.intave.module.violation.ViolationProcessor;
import de.jpx3.intave.packet.contract.immutable.OncePerTick;
import de.jpx3.intave.packet.contract.immutable.PlayerMovement;
import de.jpx3.intave.packet.contract.immutable.RespawnPacket;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.PlayerDigAction;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.user.meta.ProtocolMetadata;

import java.util.function.LongSupplier;
import java.util.function.ToDoubleBiFunction;

import static de.jpx3.intave.packet.ListenerPriority.NORMAL;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;

public final class CompletionDurationCheck extends MetaCheckPart<Interaction, CompletionDurationCheck.BreakSpeedFinishMeta> {
  private static final Correction FAST_BREAK = Correction.builderFor(Interaction.class)
    .withType(CorrectionType.BLOCK_BREAK_PREVENTION)
    .withReason("fast_break")
    .build();

  // Match the ten-tick catch-up limit used by PlayerTime.
  private static final int MAX_CATCH_UP_TICKS = 10;
  private static final long MAX_START_DELAY_MILLIS = MAX_CATCH_UP_TICKS * 50L;
  private static final int MAX_ESTIMATED_TICKS = 101;
  private final LongSupplier millis;
  private final ToDoubleBiFunction<User, BlockPosition> damage;

  public CompletionDurationCheck(Interaction parentCheck) {
    this(parentCheck, System::currentTimeMillis, MiningSpeed::damage);
  }

  CompletionDurationCheck(Interaction parentCheck, LongSupplier millis, ToDoubleBiFunction<User, BlockPosition> damage) {
    super(parentCheck, BreakSpeedFinishMeta.class);
    this.millis = millis;
    this.damage = damage;
  }

  @OnSend(stage = AFTER)
  public void sentRespawn(User user, RespawnPacket packet) {
    resetMining(user, metaOf(user));
  }

  private BreakSpeedFinishMeta currentMining(User user) {
    BreakSpeedFinishMeta meta = metaOf(user);
    if (meta.acknowledgedRespawns != user.meta().movement().acknowledgedRespawns) {
      resetMining(user, meta);
    }
    return meta;
  }

  private void resetMining(User user, BreakSpeedFinishMeta meta) {
    meta.acknowledgedRespawns = user.meta().movement().acknowledgedRespawns;
    meta.breakProcess = false;
    meta.targetBlockPosition = null;
    meta.completedTarget = null;
    meta.lastTickEndMillis = 0;
    meta.queuedDelayMillis = 0;
    meta.queuedTickEnds = 0;
  }

  // Compare arrivals with accepted ticks so filtering a movement packet cannot create a mining deficit.
  @OnReceive(stage = BEFORE)
  public void observeTick(User user, OncePerTick packet) {
    if (!countsEveryTick(user)) {
      return;
    }
    BreakSpeedFinishMeta meta = currentMining(user);
    if (!meta.breakProcess) {
      return;
    }
    if (packet.countsAsClientTick(user.protocolVersion())) {
      meta.receivedTickEnds++;
    }
    // Minecraft.continueAttack applies damage before the player moves, including on the jump tick.
    if (meta.progress < 1f && packet instanceof PlayerMovement && !((PlayerMovement) packet).isVehicleMove()
      && !user.meta().movement().ignoresMovement(packet)) {
      meta.damageBeforeMovement = (float) damage.applyAsDouble(user, meta.targetBlockPosition);
      meta.hasDamageBeforeMovement = true;
    }
  }

  // Legacy movement and modern tick ends include idle ticks. Clients in between can omit them.
  private boolean countsEveryTick(User user) {
    ProtocolMetadata protocol = user.meta().protocol();
    return protocol.sendsClientTickEnd() || protocol.emptyFlyingPacketsAreExplicitlySent();
  }

  @OnReceive(stage = AFTER, priority = NORMAL)
  public void tickUpdate(User user, OncePerTick packet) {
    if (!user.meta().movement().countsAsClientTick(packet)) {
      return;
    }
    BreakSpeedFinishMeta meta = currentMining(user);
    if (countsEveryTick(user)) {
      long now = millis.getAsLong();
      meta.queuedDelayMillis = meta.breakProcess ? 0 : remainingDelay(meta, now);
      if (now - meta.lastTickEndMillis >= 50L) {
        meta.queuedTickEnds = 0;
      }
      meta.queuedTickEnds = meta.queuedDelayMillis > 0 ? meta.queuedTickEnds + 1 : 0;
      meta.lastTickEndMillis = now;
      if (meta.breakProcess) {
        meta.acceptedTickEnds++;
      }
    }
    if (meta.breakProcess && meta.progress < 1f) {
      float tickDamage = meta.hasDamageBeforeMovement
        ? meta.damageBeforeMovement : (float) damage.applyAsDouble(user, meta.targetBlockPosition);
      meta.progress += tickDamage;
      meta.fastestDamage = Math.max(meta.fastestDamage, tickDamage);
      meta.damageTicks++;
    }
    meta.hasDamageBeforeMovement = false;
    if (meta.balance > 0) {
      meta.balance -= 0.005;
    }
  }

  public boolean completedBreak(User user, BlockPosition position) {
    return position.equals(currentMining(user).completedTarget);
  }

  /** Returns the expected damage ticks for a completed break, or zero without a duration estimate. */
  int receiveBlockAction(User user, Cancellable cancellable, PlayerDigAction digType, BlockPosition blockPosition) {
    BreakSpeedFinishMeta meta = currentMining(user);
    meta.completedTarget = null;
    if (blockPosition == null) {
      return 0;
    }
    int requiredTicks = 0;

    switch (digType) {
      case START_DESTROY_BLOCK: {
        float blockDamage = (float) damage.applyAsDouble(user, blockPosition);
        meta.breakProcess = true;
        meta.breakProcessStartTime = millis.getAsLong();
        meta.receivedTickEnds = 0;
        meta.acceptedTickEnds = 0;
        meta.hasDamageBeforeMovement = false;
        // Tick ends ahead of START have already spent part of the backlog.
        // Limit only the delay still available to this break.
        meta.startDelayMillis = Math.min(remainingDelay(meta, meta.breakProcessStartTime), MAX_START_DELAY_MILLIS);
        meta.queuedDelayMillis = 0;
        meta.fastestDamage = blockDamage;
        // START tests for an instant break. Ordinary damage is accumulated by continueDestroyBlock.
        meta.progress = blockDamage < 1f ? 0f : blockDamage;
        meta.damageTicks = blockDamage >= 1f ? 1 : 0;
        meta.targetBlockPosition = blockPosition;
        break;
      }
      case STOP_DESTROY_BLOCK: {
        BlockPosition target = meta.targetBlockPosition;
        if (target == null) {
          return 0;
        }

        float finalDamage = (float) damage.applyAsDouble(user, blockPosition);
        boolean matches = target.equals(blockPosition);
        boolean guaranteedTicks = countsEveryTick(user);
        if (matches && !guaranteedTicks) {
          // Stationary clients in these versions can omit ticks. Their distribution across speeds is unknown.
          requiredTicks = damageTicks(0f, 0, Math.max(meta.fastestDamage, finalDamage));
        } else {
          requiredTicks = damageTicks(matches ? meta.progress : 0f, matches ? meta.damageTicks : 0, finalDamage);
        }
        // Retain the existing wall-clock scoring ceiling even when a long dig has more observed ticks.
        long requiredDuration = Math.min(requiredTicks, MAX_ESTIMATED_TICKS) * 50L;
        long actualDuration = millis.getAsLong() - meta.breakProcessStartTime;
        // Prediction needs enough damage even before an early stop would trigger a correction.
        // STOP can contribute the last tick. Only clients that omit idle ticks need a time estimate.
        float progress = meta.progress + finalDamage;
        if (!guaranteedTicks && progress < 1f) {
          long omittedTicks = Math.max(0L, actualDuration / 50L - meta.damageTicks);
          progress += omittedTicks * Math.max(meta.fastestDamage, finalDamage);
        }
        if (matches && meta.breakProcess && finalDamage > 0 && progress >= 1f) {
          meta.completedTarget = target;
        }
        // STOP precedes the last tick end. Delivery jitter changes elapsed time but cannot add damage ticks.
        int availableTicks = meta.acceptedTickEnds + 1;
        boolean completeHistory = guaranteedTicks && meta.receivedTickEnds == meta.acceptedTickEnds;
        boolean missingTicks = matches && completeHistory && availableTicks < requiredTicks;
        if (matches && availableTicks >= requiredTicks) {
          actualDuration += meta.startDelayMillis;
        }
        long exceeded = Math.max(0, requiredDuration - actualDuration);

        if ((missingTicks || exceeded > 100) && meta.balance++ >= 2) {
          String details = missingTicks
            ? availableTicks + " of " + requiredTicks + " mining ticks"
            : MathHelper.formatDouble(exceeded / 50d, 2) + " ticks faster than expected";
          ViolationProcessor violationProcessor = Modules.violationProcessor();
          Violation violation = Violation.builderFor(Interaction.class)
            .forUser(user).withTranslatedMessage("violation.breakSpeed").withDetails(details)
            .withVL(10).build();
          ViolationContext violationContext = violationProcessor.processViolation(violation);
          if (violationContext.shouldCounterThreat()
            && Modules.correctionProcessor().apply(user, FAST_BREAK, () -> cancellable.setCancelled(true))) {
            parentCheck().refreshAfterCancelledBreak(user, target);
          }
        }
        // A completed break clears the active target just like an abort.
      }
      case ABORT_DESTROY_BLOCK:
        meta.breakProcessStartTime = millis.getAsLong();
        meta.targetBlockPosition = null;
        meta.breakProcess = false;
    }
    return requiredTicks;
  }

  private long remainingDelay(BreakSpeedFinishMeta meta, long now) {
    if (meta.lastTickEndMillis == 0 || now < meta.lastTickEndMillis) {
      return 0;
    }
    // A delivery backlog can start with tick ends before START. Each compressed interval
    // uses up part of that delay. A normally spaced tick ends the previous backlog.
    long interval = now - meta.lastTickEndMillis;
    if (interval >= 50L) {
      return interval - 50L;
    }
    if (meta.queuedTickEnds >= MAX_CATCH_UP_TICKS) {
      return 0;
    }
    return Math.max(0L, meta.queuedDelayMillis - (50L - interval));
  }

  private int damageTicks(float progress, int ticks, float finalDamage) {
    if (Float.isNaN(progress) || (progress < 1f && !(finalDamage > 0f))) {
      return 0;
    }
    // STOP can arrive before the last tick end. Bound only the projection for unobserved ticks.
    int projected = 0;
    while (progress < 1f && projected < MAX_ESTIMATED_TICKS) {
      progress += finalDamage;
      projected++;
    }
    return ticks + projected;
  }

  public static final class BreakSpeedFinishMeta extends CheckCustomMetadata {
    private int acknowledgedRespawns;
    public BlockPosition targetBlockPosition;
    private BlockPosition completedTarget;
    private float progress;
    private float fastestDamage;
    private float damageBeforeMovement;
    private boolean hasDamageBeforeMovement;
    private int damageTicks;
    public boolean breakProcess;
    public long breakProcessStartTime;
    private long lastTickEndMillis;
    private long queuedDelayMillis;
    private int queuedTickEnds;
    private long startDelayMillis;
    private int receivedTickEnds;
    private int acceptedTickEnds;
    public double balance;
  }
}

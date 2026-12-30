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

package de.jpx3.intave.check.combat;

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.IntavePlugin;
import ac.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.check.CheckStatistics;
import de.jpx3.intave.check.CheckViolationLevelDecrementer;
import de.jpx3.intave.check.MetaCheck;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.diagnostic.LatencyStudy;
import de.jpx3.intave.item.EquipmentSlot;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.item.ItemStack.AttackRange;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.feedback.analysis.LatencyProfile;
import de.jpx3.intave.module.feedback.analysis.LatencyProfile.LatencyInfo;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.module.mitigate.AttackNerfStrategy;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.module.violation.ViolationContext;
import de.jpx3.intave.packet.contract.immutable.ArmSwing;
import de.jpx3.intave.packet.contract.immutable.BlockDigPacket;
import de.jpx3.intave.packet.contract.immutable.ClientTickEndPacket;
import de.jpx3.intave.packet.contract.immutable.EntityInteraction;
import de.jpx3.intave.packet.contract.immutable.RespawnPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerMovement;
import de.jpx3.intave.packet.event.PacketEvent;
import de.jpx3.intave.player.inventory.PlayerInventory;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.*;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.ProtocolVersions;
import de.jpx3.intave.world.raytrace.ItemAttackRay;
import de.jpx3.intave.world.raytrace.Raytrace;
import de.jpx3.intave.world.raytrace.Raytracing;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.function.Function;

import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.math.MathHelper.formatDouble;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.DISPLAY_IN_ALL_VERBOSE_MODES;
import static de.jpx3.intave.module.violation.Violation.ViolationFlags.DONT_PROCESS_VIOSTAT;
import static de.jpx3.intave.packet.ListenerPriority.*;
import static de.jpx3.intave.packet.ListenerStage.AFTER;
import static de.jpx3.intave.packet.ListenerStage.MUTABLE;
import static de.jpx3.intave.share.EntityUseAction.ATTACK;
import static de.jpx3.intave.share.PlayerDigAction.STAB;

public final class Hitbox extends MetaCheck<Hitbox.HitboxMeta> {
  private static final String REACH_PREFIX = ChatColor.DARK_AQUA + "[Reach] ";
	private final CheckViolationLevelDecrementer hitboxDecrementer, reachDecrementer, timeoutDecrementer;
  private final boolean zeroNetworkTolerance;
  private final double VL_DECREMENT_PER_ATTACK = 0.125;
  private static final int MAX_ALLOWED_PENDING_ATTACKS = 10;

  public Hitbox() {
    super("Hitbox", "hitbox", HitboxMeta.class);
	  this.hitboxDecrementer = new CheckViolationLevelDecrementer(this, "applicable-thresholds.hitbox", VL_DECREMENT_PER_ATTACK * 0.5);
    this.reachDecrementer = new CheckViolationLevelDecrementer(this, "applicable-thresholds.reach", VL_DECREMENT_PER_ATTACK * 2);
    this.timeoutDecrementer = new CheckViolationLevelDecrementer(this, "applicable-thresholds.timeout", VL_DECREMENT_PER_ATTACK * 1.5);
    IntavePlugin plugin = IntavePlugin.singletonInstance();
    this.zeroNetworkTolerance = plugin.getConfig().getBoolean("checks.timer.low-tolerance", false) && plugin.getConfig().getBoolean("checks.timer.block-stutter-hits", false);
    // Send a notice message to the server owner if zero tolerance is enabled
    if (zeroNetworkTolerance) {
      IntaveLogger.logger().info("Zero network tolerance enabled");
    }
  }

  @OnSend(stage = AFTER)
  public void sentRespawn(User user, RespawnPacket packet) {
    clearPendingAttacks(user, metaOf(user));
  }

  private HitboxMeta currentAttacks(User user) {
    HitboxMeta meta = metaOf(user);
    if (meta.acknowledgedRespawns != user.meta().movement().acknowledgedRespawns) {
      clearPendingAttacks(user, meta);
    }
    return meta;
  }

  private void clearPendingAttacks(User user, HitboxMeta meta) {
    meta.acknowledgedRespawns = user.meta().movement().acknowledgedRespawns;
    meta.queuedActions.clear();
    meta.flyingPacketCounter = 0;
    meta.lastPosition = null;
  }

  @OnReceive(priority = LAST)
  public void receiveUseEntityPacket(
    User user, Cancellable cancellable, EntityInteraction packet, PacketEvent event
  ) {
    if (packet.action() == ATTACK) {
      int entityId = packet.entityId();
      ConnectionMetadata connection = user.meta().connection();
      Entity entity = connection.clientEntityById(entityId);
      if (entity == null) {
        if (connection.serverEntityById(entityId) != null) {
          Correction correction = preventAttack("unconfirmed_target", entityId);
          Modules.correctionProcessor().apply(user, correction, () -> cancellable.setCancelled(true));
          Violation violation = Violation.builderFor(Hitbox.class)
            .forUser(user)
            .withTranslatedMessage("violation.unconfirmedTarget")
            .withDetails("entity " + entityId)
            .withVL(0)
            .appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
            .build();
          Modules.violationProcessor().processViolation(violation);
          debugReachSkipped(user, entityId, "spawn not confirmed");
        } else {
          debugReachSkipped(user, entityId, "target not tracked");
        }
        return;
      }

      AbilityMetadata abilities = user.meta().abilities();
      MovementMetadata movement = user.meta().movement();
      List<Action> pendingActions = currentAttacks(user).queuedActions;
      boolean debugReach = user.receives(MessageChannel.DEBUG_REACH);
      boolean playerDead = user.isDeadOnServer();
      // Allow attacks on invalid entity states
      if (entity.isInVehicle() || !canTraceTarget(user, entity)
        || playerDead
        || abilities.inGameModeIncludePending(GameMode.SPECTATOR)
      ) {
        if (debugReach) {
          String reason = entity.isInVehicle() ? "target in vehicle"
            : !canTraceTarget(user, entity) ? "target not alive or projectile position uncertain"
            : playerDead ? "player not alive"
            : "spectator mode";
          Attack snapshot = new Attack(entityId, entity, entity.pendingFeedbackPackets(), movement.pose(), user);
          user.sendMessage(skippedReach(entityId, reason) + reachSnapshotDetails(user, snapshot));
        }
        return;
      }

      // Keep the packet-time item range even if the hotbar changes before queued processing.
      Attack attack = new Attack(entityId, entity, entity.pendingFeedbackPackets(), movement.pose(), user);
      if (!attack.reachKnown()) {
        if (debugReach) {
          user.sendMessage(skippedReach(entityId, "item attack range unavailable") + reachSnapshotDetails(user, attack));
        }
        return;
      }

      boolean inTeleport = movement.ticksPast(TELEPORT) == 0;
      boolean allowImmediately = !inTeleport && !entityInTimeout(user, entity, attack.pendingFeedbackPackets());
      Raytrace preliminary = null;
      if (allowImmediately && !attack.pistonExempt()) {
        // Make a first attempt at ray-tracing to enhance player experience
        preliminary = attack.raytrace(user, computeExpansionFor(user, entity, true));
        allowImmediately = preliminary.withinReach(attack.maximumReach());
      }
      if (debugReach) {
        String firstTrace = "";
        if (preliminary != null) {
          firstTrace = ChatColor.GRAY + "  First trace " + (preliminary.missed() ? ChatColor.GOLD + "miss"
            : ChatColor.WHITE + formatDouble(preliminary.reach(), 4) + " blocks");
        }
        user.sendMessage(REACH_PREFIX + ChatColor.AQUA + "Attack" + reachTarget(entityId)
          + reachSnapshotDetails(user, attack) + firstTrace);
      }

      boolean pendingPushable = pendingActions.size() < MAX_ALLOWED_PENDING_ATTACKS;
      boolean resendLater = !allowImmediately && pendingPushable;
      if (!pendingPushable) {
        Correction correction = preventAttack("attack_queue_full", entityId);
        Modules.correctionProcessor().apply(user, correction, () -> cancellable.setCancelled(true));
      } else if (resendLater) {
        attack.replay = user.binding().replayTaskFor(event.packet());
        cancellable.setCancelled(true);
      }
      if (pendingPushable && user.receives(MessageChannel.DEBUG_PACKET_HOLD)) {
        if (resendLater) {
          user.sendMessage("%PH " + ChatColor.RED + "Await ATTACK at " + (System.currentTimeMillis() % 1000) + " since prelim ray failed");
        } else {
          user.sendMessage("%PH " + ChatColor.GREEN + "Allowing ATTACK without hold at " + (System.currentTimeMillis() % 1000));
        }
      }
      // Only add attack to queue if queue size is small enough
      if (pendingPushable) {
        pendingActions.add(attack);
      } else {
        debugReachSkipped(user, entityId, "attack queue full");
        Violation violation = Violation.builderFor(Hitbox.class)
          .forUser(user).withTranslatedMessage("violation.manyTargets")
          .withDetails("queued " + pendingActions.size() + " attacks")
          .withVL(0)
          .appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
          .build();
        Modules.violationProcessor().processViolation(violation);
      }
    }
  }

  private boolean canTraceTarget(User user, Entity entity) {
    if (entity.hasTypeData() && entity.typeData().isFireball()) {
      // Large fireballs have no health. Only use a known client position for deflections.
      return user.meta().protocol().emptyFlyingPacketsAreExplicitlySent()
        && entity.typeData().isLargeFireball() && entity.clientSynchronized && !entity.fakeDead;
    }
    return entity.isEntityAlive();
  }

  @OnReceive
  public void receiveStab(User user, BlockDigPacket packet) {
    if (packet.action() != STAB || !user.receives(MessageChannel.DEBUG_REACH)) {
      return;
    }

    PlayerInventory items = user.meta().inventory().playerInventory();
    String hand;
    AttackRange range;
    synchronized (items) {
      hand = Attack.describeHand(items);
      range = items.mainHandAttackRange();
    }
    String ray = "Range unknown";
    if (range != null) {
      boolean creative = user.meta().abilities().inGameMode(GameMode.CREATIVE);
      double end = range == AttackRange.STANDARD ? Raytracing.reachDistanceOf(user) : range.maximum(creative);
      ray = "Base ray " + formatDouble(range.minimum(creative), 4) + " to " + formatDouble(end, 4)
        + " plus forward movement  Margin " + formatDouble(range.hitboxMargin(), 4);
    }
    user.sendMessage(REACH_PREFIX + ChatColor.AQUA + "Spear jab" + ChatColor.GRAY
      + "  Server selects targets  " + ChatColor.WHITE + hand + ChatColor.GRAY + "  " + ray);
  }

  private String reachTarget(int entityId) {
    return ChatColor.GRAY + "  Target " + ChatColor.WHITE + "#" + entityId;
  }

  private String reachSnapshotDetails(User user, Attack attack) {
    double base = Raytracing.reachDistanceOf(user);
    String limit = attack.reachKnown() ? formatDouble(attack.maximumReach(), 4) : "unknown";
    return ChatColor.WHITE + "  " + attack.handDescription
      + ChatColor.GRAY + attack.limitLabel() + ChatColor.WHITE + limit
      + (!attack.reachKnown() || base != attack.maximumReach() ? ChatColor.GRAY + "  Base " + ChatColor.WHITE + formatDouble(base, 4) : "")
      + (attack.hitboxMargin() > 0 ? ChatColor.GRAY + "  Margin " + ChatColor.WHITE + formatDouble(attack.hitboxMargin(), 4) : "")
      + (attack.usedPreviousSpearReach() ? ChatColor.GOLD + "  Previous spear this tick" : "");
  }

  private String skippedReach(int entityId, String reason) {
    return REACH_PREFIX + ChatColor.GOLD + "Skipped" + reachTarget(entityId) + ChatColor.GRAY + "  " + reason;
  }

  private void debugReachSkipped(User user, int entityId, String reason) {
    if (user.receives(MessageChannel.DEBUG_REACH)) {
      user.sendMessage(skippedReach(entityId, reason));
    }
  }

  @OnReceive(priority = LAST)
  public void receiveArmAnimationPacket(User user, Cancellable cancellable, ArmSwing packet, PacketEvent event) {
    HitboxMeta meta = currentAttacks(user);
    List<Action> pendingActions = meta.queuedActions;

    Action lastAction = pendingActions.isEmpty() ? null : pendingActions.get(pendingActions.size() - 1);
    if (!(lastAction instanceof Attack) || !lastAction.shouldResend()) {
      return;
    }

    // Only add arm animations to queue if queue size is small enough
    if (pendingActions.size() < MAX_ALLOWED_PENDING_ATTACKS) {
      pendingActions.add(new Action(user.binding().replayTaskFor(event.packet())));
      cancellable.setCancelled(true);
    }
  }

  @OnReceive(stage = MUTABLE, priority = LATER)
  public void receiveMovementPacket(User user, MutablePlayerMovement packet) {
    if (!user.meta().movement().countsAsClientTick(packet)) return;
    processQueuedAttacks(user, !packet.hasPosition());
  }

  @OnReceive(stage = AFTER, priority = FIRST)
  public void receiveClientTickEnd(User user, ClientTickEndPacket packet) {
    processQueuedAttacks(user, false);
  }

  private void processQueuedAttacks(User user, boolean flyingWithoutPosition) {

    HitboxMeta meta = currentAttacks(user);
    MovementMetadata movement = user.meta().movement();
    ProtocolMetadata protocol = user.meta().protocol();
    List<Action> pendingAttacks = meta.queuedActions;
    // Clear attacks if recently teleported
    if (movement.ticksPast(TELEPORT) <= 1 || movement.awaitTeleport) {
      for (Action pendingAction : pendingAttacks) {
        if (pendingAction instanceof Attack) {
          debugReachSkipped(user, ((Attack) pendingAction).entityId(), "teleport in progress");
        }
      }
      pendingAttacks.clear();
    }
    if (flyingWithoutPosition) {
      meta.flyingPacketCounter++;
    } else {
      meta.flyingPacketCounter = 0;
    }
    // Process all pending attacks
    for (Action pendingAction : pendingAttacks) {
      if (pendingAction instanceof Attack) {
        Attack pendingAttack = (Attack) pendingAction;
        boolean playerDead = user.isDeadOnServer();
        Entity attackedEntity = user.meta().connection().clientEntityById(pendingAttack.entityId);

        if (user.receives(MessageChannel.DEBUG_PACKET_HOLD)) {
          if (pendingAttack.shouldResend()) {
            user.sendMessage("%PH " + ChatColor.YELLOW + "Processing ATTACK at " + (System.currentTimeMillis() % 1000));
          }
        }

        // Once again ignore invalid entity states to make sure nothing is processed wrongly
        if (playerDead
          || attackedEntity == null
          || attackedEntity != pendingAttack.target
          || (attackedEntity.hasTypeData() && attackedEntity.typeData().isFireball() && !canTraceTarget(user, attackedEntity))
        ) {
          String reason = playerDead ? "player no longer alive"
            : attackedEntity == null ? "target no longer tracked"
            : attackedEntity != pendingAttack.target ? "target replaced"
            : "fireball position uncertain";
          debugReachSkipped(user, pendingAttack.entityId(), reason);
          pendingAttack.replayIfHeld();
          continue;
        }

        boolean hasNotTimedOut = !entityInTimeout(user, attackedEntity, pendingAttack.pendingFeedbackPackets());
        boolean unsafeSynchronization = movement.dropPostTickMotionProcessing && protocol.protocolVersion() >= 755;
        boolean entityOutOfSync = (!protocol.emptyFlyingPacketsAreExplicitlySent() && !protocol.sendsClientTickEnd() && movement.receivedFlyingPacketIn(2))
          || !pendingAttack.targetSynchronized || !attackedEntity.clientSynchronized || unsafeSynchronization;

        // As entity attack redirections are processed inside this, we don't need to do anything extra to block hits besides
        // just not raytracing
        if (hasNotTimedOut) {
          if (pendingAttack.pistonExempt()) {
            debugReachSkipped(user, pendingAttack.entityId(), "target position uncertain after piston contact");
            pendingAttack.replayIfHeld();
            continue;
          }
          // This might seem confusing but this is definitely required! DO NOT TINKER
          if (entityOutOfSync) {
            processAttackRaytraceBruteforceFor(user, attackedEntity, pendingAttack);
          } else {
            processAttackRaytraceFor(user, attackedEntity, pendingAttack, computeExpansionFor(user, attackedEntity, false));
          }
        } else {
          debugReachSkipped(user, pendingAttack.entityId(), "entity position timed out");
          rejectHeldAttack(user, pendingAttack, "entity_timeout");
        }
      } else {
        pendingAction.replayIfHeld();
      }
    }
    pendingAttacks.clear();
  }

  // Block any latency abusing cheats
  private boolean entityInTimeout(User user, Entity attackedEntity, long pendingFeedbacks) {
    Player player = user.player();
    MetadataBundle meta = user.meta();
    ViolationMetadata violationLevel = meta.violationLevel();
    ConnectionMetadata connection = meta.connection();

    if (!attackedEntity.typeData().isLivingEntity()) {
      return false;
    }

    boolean isPlayer = attackedEntity.isPlayer;

    int maximumPendingFeedbackPackets = trustFactorSetting("pending-allowance", player) + (int) MathHelper.minmax(1, LatencyStudy.cachedAverage(), 20) + 2;
    LatencyStudy.enterHit((short) pendingFeedbacks);

    // protection 1: absolute limit
    boolean entityHasTimedOut = false;

    if (pendingFeedbacks >= maximumPendingFeedbackPackets + 2 && isPlayer) {
      Violation violation = Violation.builderFor(Hitbox.class)
        .forPlayer(player).withCustomThreshold("timeout")
        .withVL(0.5)
        .withTranslatedMessage("violation.oldPosition")
        .withDetails("already " + pendingFeedbacks + " new packets, latency: " +user.latency() + "ms")
        .appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
        .build();
      Modules.violationProcessor().processViolation(violation);
      entityHasTimedOut = true;
    }

    // protection 2: entity too far away
    double trustfactorBaseDistanceLimit = trustFactorSetting("pending-distance", player);
    double actualDistance = attackedEntity.serverClientPositionOffset();
    boolean distanceOverLimit = actualDistance > trustfactorBaseDistanceLimit;

//    if (distanceOverLimit && isPlayer) {
//      boolean needsToBeBlocked = user.trustFactor().atOrBelow(TrustFactor.RED);
//
//      Violation violation = Violation.builderFor(Hitbox.class)
//        .forPlayer(player).withCustomThreshold("timeout")
//        .withVL(0.5)
//        .withMessage("attacked high-risk player position")
//        .withDetails("client/server offset is " + formatDouble(actualDistance, 2) + " blocks")
//        .appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
//        .build();
//      Modules.violationProcessor().processViolation(violation);
//      if (needsToBeBlocked) {
//        entityHasTimedOut = true;
//      }
//    }

    // protection 3: short transaction ping based limit
    double multiplier = 0.95;// - ((violations.backtrackVL / 30) * 0.1);
    double shortTransactionPingAverage = connection.shortTransactionPingAverage() / 50d;
    double normalTransactionPingAverage = connection.transactionPingAverage() / 50d;
    double largerTransactionPingAverage = Math.max(shortTransactionPingAverage, normalTransactionPingAverage);

    double unroundedTicksOverLimit = pendingFeedbacks - Math.ceil((largerTransactionPingAverage * multiplier)/* + 0.25*/);
    int ticksOverLimit = (int) Math.floor(unroundedTicksOverLimit);

    LatencyProfile latency = connection.feedback().latency();
    long discrepancyInMs = latency.entityLatencyDiscrepancy();
    if (discrepancyInMs > 50 && ticksOverLimit >= 0) {
      double general = latency.generalLatency();
      double combat = latency.entityNearLatency();

      if (Math.abs(general - combat) > 75) {
        Violation violation = Violation.builderFor(Hitbox.class)
          .forPlayer(player).withCustomThreshold("timeout")
          .withVL(2)
          .withTranslatedMessage("violation.latency")
          .withDetails(((int)general) + "ms to " + ((int)combat) + "ms combat")
          .appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
          .build();
        ViolationContext violationContext = Modules.violationProcessor().processViolation(violation);
        double after = violationContext.violationLevelAfter();
        if (after > 30) {
          entityHasTimedOut = true;
          user.nerf(AttackNerfStrategy.CANCEL, Hitbox.class, "67");
        }
      }

    }

    // protection 4: long-term protection
    LatencyInfo mostSuspiciousLatency = latency.consumeHighestOutlier();
    if (mostSuspiciousLatency != null) {
      String entityName = attackedEntity.entityName();
      boolean faring = mostSuspiciousLatency.faring();
      long highest = mostSuspiciousLatency.latency();
      double mean = latency.meanLatency();
      double stdDev = latency.stdDev();
      double zScore = (highest - mean) / stdDev;
      boolean frequencyMismatch = latency.recentlyDetectedForFreqMisrep();
      double addedVl = (zScore > 4.5 ? 1 : 0.5);
      if (frequencyMismatch) {
        addedVl += 0.5;
      }
      if (faring) {
        addedVl += 0.25;
      }
      violationLevel.backtrackVL = Math.min(violationLevel.backtrackVL + addedVl, 13);
      if (violationLevel.backtrackVL > 3) {
        String extras = ((faring || frequencyMismatch) ? ", " : "") + (faring ? "f" : "") + (frequencyMismatch ? "m-"+latency.lastFreqMisrepMessage().replace(" ", "") : "");
        // Message: attacked expired position of <entity>
        // Details: Latency ~ N(μ, σ²) shows attack outlier probability of <probability>%
        Violation violation = Violation.builderFor(Hitbox.class)
          .forPlayer(player).withCustomThreshold("timeout")
          .withVL((violationLevel.backtrackVL - 3) * 0.5)
          .withTranslatedMessage("violation.delayed", entityName.toLowerCase(Locale.ROOT))
//            .withDetails("N("+((int)highest)+" | " + ((int)mean) + ", " + ((int)stdDev) + ") = " + formatDouble(latencyProbability * 100, 9) + "%")
//            .withDetails(((int) highest) + "ms unlikely: " + formatDouble(latencyProbability * 100, 9) + "%")
          .addGranular("EXPR", "N("+((int)highest)+" | " + ((int)mean) + ", " + ((int)stdDev) + ")")
          .addGranular("PROB", formatDouble(latency.latencyProbability(highest) * 100, 12))
          .addGranular("FREQ", latency.recentlyDetectedForFreqMisrep() ? latency.lastFreqMisrepMessage() : "NONE")
          .withDetails(((int) highest) + ", "+((int) mean) + ", " + ((int) stdDev) + " = " + formatDouble(zScore, 2) + extras)
          .appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
          .build();

        boolean certain = faring && frequencyMismatch;

        ViolationContext violationContext = Modules.violationProcessor().processViolation(violation);
        double after = violationContext.violationLevelAfter();

        if (certain && after > 5) {
          entityHasTimedOut = true;
          violationLevel.lastBacktrackHitCancelRequest = System.currentTimeMillis();
          user.nerf(AttackNerfStrategy.CANCEL, Hitbox.class, "BCKTRK");
        }
        if (after > 30 /*&& !IntaveControl.GOMME_MODE*/) {
          entityHasTimedOut = true;
          violationLevel.lastBacktrackHitCancelRequest = System.currentTimeMillis();
          user.nerf(AttackNerfStrategy.CANCEL, Hitbox.class, "67");
        }

        violationLevel.lastBacktrackVLChange = System.currentTimeMillis();
      }
    }

    if (System.currentTimeMillis() - violationLevel.lastBacktrackHitCancelRequest < 5_000 && ticksOverLimit >= -1) {
      entityHasTimedOut = true;
    }

    if (!entityHasTimedOut) {
      timeoutDecrementer.decrement(user, 0.01);
    }

    if (System.currentTimeMillis() - violationLevel.lastBacktrackVLChange > 7_500) {
      violationLevel.backtrackVL = Math.max(0, violationLevel.backtrackVL - 1);
      violationLevel.lastBacktrackVLChange = System.currentTimeMillis();
    }

    return entityHasTimedOut;
  }

  /**
   * Processes the reach check 3x for all possible entity and player positions (Interpolation in
   * client is 3 ticks long). Takes the lowest reach calculated as a result of the calculation.
   *
   * <p>This is required when we don't know the exact position of the entity as the player either
   * didn't send flying packets or it's not synchronized yet
   *
   * @param user   The user which attacked
   * @param entity The attacked entity
   * @param attack The current attack
   * @since 14.5.8
   */
  private void processAttackRaytraceBruteforceFor(User user, Entity entity, Attack attack) {
    Raytrace lowestRaytrace = attack.raytrace(user, 0.25f);
    if (!lowestRaytrace.withinReach(attack.maximumReach())) {
      int maxEntriesBack = trustFactorSetting("pending-allowance", user.player())
        + (int) MathHelper.minmax(0, LatencyStudy.cachedAverage(), 20);
      lowestRaytrace = attack.traceHistory(user, attack.origin, maxEntriesBack, lowestRaytrace);
      if (!lowestRaytrace.withinReach(attack.maximumReach())) {
        lowestRaytrace = attack.traceHistory(user, user.meta().movement().position(), maxEntriesBack, lowestRaytrace);
      }
    }
    processResult(user, lowestRaytrace, entity, attack, (float) Math.max(0.25D, attack.hitboxMargin()), true);
  }

  /**
   * Processes the reach check for a given user
   *
   * @param user      The user which attacked
   * @param entity    The attacked entity
   * @param attack    The current attack
   * @param expansion The hit-box expansion applied for the player (this differs depending on the
   *                  client)
   * @since 14.5.8
   */
  private void processAttackRaytraceFor(User user, Entity entity, Attack attack, float expansion) {
    Raytrace raytrace = attack.raytrace(user, expansion);
    processResult(user, raytrace, entity, attack, (float) Math.max(expansion, attack.hitboxMargin()), false);
  }

  /**
   * Processes the raytrace result and creates violations from it if calculations exceed legit
   * values
   *
   * @param user      The user to process the raytrace for
   * @param raytrace  The raytrace
   * @param"attacked  The attacked entity
   * @param attack    The attack to be processed
   * @param expansion The hit-box expansion used while raytracing
   * @param estimated Whether the raytrace was estimated or not (will not give vl if it is)
   * @since 14.5.8
   */
  private void processResult(
    User user, Raytrace raytrace,
    Entity attacked, Attack attack,
    float expansion, boolean estimated
  ) {
    Player player = user.player();
    MetadataBundle meta = user.meta();
    String entityName = attacked.entityName();
    double maximumReach = attack.maximumReachAtPitch(meta.movement().rotationPitch);
    meta.attack().setLastReach(raytrace.reach());
    RaytraceResult result = RaytraceResult.of(raytrace, maximumReach);
    if (user.receives(MessageChannel.DEBUG_REACH)) {
      String measured = "";
      if (!raytrace.missed()) {
        measured = ChatColor.WHITE + "  " + formatDouble(raytrace.reach(), 4) + " blocks";
        Modules.debugBoxes().recordReach(user, raytrace.reach());
      }
      user.sendMessage(REACH_PREFIX + result.debugLabel + measured + reachTarget(attack.entityId())
        + ChatColor.GRAY + attack.limitLabel() + ChatColor.WHITE + formatDouble(maximumReach, 4)
        + ChatColor.GRAY + "  Expansion " + ChatColor.WHITE + formatDouble(expansion, 4)
        + ChatColor.GRAY + "  Delay " + ChatColor.WHITE + attack.delay() + " ms"
        + (estimated ? ChatColor.GOLD + "  Estimated" : ""));
    }
    int vl = calculateVlFor(user, raytrace, result, attacked, expansion, estimated);
    String messageKey, details, thresholdKey;
    double reach;

    Map<String, String> granular = new LinkedHashMap<>();
    granular.put("name", attacked.entityName());
    granular.put("size", String.valueOf(attacked.typeData().size()));

    if (result != RaytraceResult.VALID) {
      List<String> positionChanges = attacked.positionChanges();
      if (positionChanges != null && !positionChanges.isEmpty()) {
        int size = positionChanges.size();
        for (int i = 5; i < size; i++) {
          granular.put(String.valueOf((i - size)), positionChanges.get(i));
        }
      }
    }
    switch (result) {
      case MISS: {
        messageKey = "violation.miss";
        details = "missed hit";
        granular.put("TYPE", "MISS");
        granular.put("RAY_FROM", raytrace.from().toString());
        granular.put("RAY_TO", raytrace.to() == null ? "null" : raytrace.to().toString());
        granular.put("POSE", attack.pose() + "");
        granular.put("AFTER_POSE", user.meta().movement().pose().name());

        thresholdKey = "applicable-thresholds.hitbox";
        metaOf(user).lastReachDetection = System.currentTimeMillis();
        reach = 10;
        break;
      }
      case REACH: {
        String displayReach = formatDouble(raytrace.reach(), 4);
        messageKey = "violation.reach";
//        if (IntaveControl.GOMME_MODE) {
          details = displayReach + " blocks";
//        } else {
//          details = raytrace.from() + " ray to " + (raytrace.to() == null ? "/" + attacked.position.toPosition() + "/" : raytrace.to()) + " :: " + displayReach + " blocks";
//        }
        granular.put("TYPE", "REACH");
        granular.put("RAY_FROM", raytrace.from().toString());
        granular.put("RAY_TO", raytrace.to() == null ? "null" : raytrace.to().toString());
        granular.put("REACH", displayReach);
        thresholdKey = "applicable-thresholds.reach";
        reach = raytrace.reach();
        metaOf(user).lastReachDetection = System.currentTimeMillis();
        break;
      }
      default: {
        hitboxDecrementer.decrement(user, VL_DECREMENT_PER_ATTACK);
        reachDecrementer.decrement(user, VL_DECREMENT_PER_ATTACK);
        if (raytrace.reach() > 2.8 && user.meta().punishment().nerferOfType(AttackNerfStrategy.CANCEL_FIRST_HIT).active()) {
          rejectHeldAttack(user, attack, "cancel_first_hit");
        } else {
          attack.replayIfHeld();
        }
        return;
      }
    }

    granular.put("s/c v", MinecraftVersion.current().getVersion() + " / " + user.protocolVersion());
    if (startsWithVowel(entityName)) messageKey += "An";
    if (estimated) messageKey += "Estimated";
    Violation violation = Violation.builderFor(Hitbox.class)
      .forPlayer(player).withTranslatedMessage(messageKey, entityName.toLowerCase()).withDetails(details)
      .withCustomThreshold(thresholdKey).withVL(vl)
      .withGranulars(granular)
      .withPlaceholder("reach", formatDouble(reach, 4))
      .appendFlags(estimated ? DONT_PROCESS_VIOSTAT : 0)
      .build();
    ViolationContext violationContext = Modules.violationProcessor().processViolation(violation);
    // Apply damage cancel after 50 VL
    if (violationContext.violationLevelAfter() > 50 && !estimated) {
      // dmc3
      user.nerf(AttackNerfStrategy.CRITICALS, Hitbox.class, "3");
      user.nerf(AttackNerfStrategy.BURN_LONGER, Hitbox.class, "3");
      user.nerf(AttackNerfStrategy.BLOCKING, Hitbox.class, "3");
    }
    // Only allow attack if player has bypass trust-factor
    if (user.trustFactor().atLeast(TrustFactor.BYPASS)) {
      attack.replayIfHeld();
      statisticApply(user, CheckStatistics::increasePasses);
    } else {
      rejectHeldAttack(user, attack, result == RaytraceResult.MISS ? "hitbox_miss" : "reach");
    }
  }

  private Correction preventAttack(String reason, int entityId) {
    return Correction.builderFor(Hitbox.class)
      .withType(CorrectionType.ATTACK_PREVENTION)
      .withReason(reason)
      .withDetails("entity " + entityId)
      .build();
  }

  private void rejectHeldAttack(User user, Attack attack, String reason) {
    if (!attack.shouldResend()) {
      return;
    }
    Correction correction = preventAttack(reason, attack.entityId());
    if (!Modules.correctionProcessor().apply(user, correction, () -> attack.replay = null)) {
      attack.replayIfHeld();
    }
  }

  /**
   * Computes violation points for an evaluated {@link Raytrace} which will get applied to a {@link
   * Player}
   *
   * @param user      The user to compute violation points for
   * @param raytrace  The raytrace
   * @param result    The raytrace result
   * @param attacked  The attacked entity
   * @param expansion The hit-box expansion used
   * @param estimated Whether the raytrace was estimated or not
   * @return The computed violation points
   * @since 14.5.8
   */
  private int calculateVlFor(
    User user, Raytrace raytrace,
    RaytraceResult result, Entity attacked,
    float expansion, boolean estimated
  ) {
    HitboxMeta hitboxMeta = metaOf(user);
    Position targetPosition = raytrace.to();
    boolean invalidRaytrace = targetPosition != null
      && hitboxMeta.lastPosition != null
      && targetPosition.distance(hitboxMeta.lastPosition) == 0;
    if (user.meta().movement().isInVehicle()) {
      invalidRaytrace = true;
    }
    // Do not apply violation points if the raytrace was estimated or invalid
    if (estimated || invalidRaytrace) {
      return 0;
    }
    int vl = result.baseVLForAttack(attacked);
    // Reduce vl if hit-box was enlarged due to flying packets
    if (expansion > 0.1f) {
      vl /= 2;
    }
    hitboxMeta.lastPosition = raytrace.to();
    return vl;
  }

  private float computeExpansionFor(User user, Entity target, boolean isPre) {
    MetadataBundle meta = user.meta();
    ProtocolMetadata clientData = meta.protocol();
	  HitboxMeta hitboxMeta = metaOf(user);

    if (target.hasTypeData() && target.typeData().isLargeFireball()) {
      // EntityFireball uses a full block for picking, plus the usual legacy position uncertainty.
      return hitboxMeta.flyingPacketCounter > 0 ? 1.03f : 1.0f;
    }
    boolean sendsClientTickEnd = user.meta().protocol().sendsClientTickEnd();

    float baseline;
    // Process 1.8 and lower
    if (clientData.emptyFlyingPacketsAreExplicitlySent()) {
      baseline = hitboxMeta.flyingPacketCounter > 0 ? 0.13f : 0.1f;
    } else {
      baseline = sendsClientTickEnd ? 0.04f : 0.13f;
    }
    if (isPre && !sendsClientTickEnd && System.currentTimeMillis() - hitboxMeta.lastReachDetection > 20_000) {
      baseline += 0.75f;
    }
    return baseline;
  }

  private boolean startsWithVowel(String entityName) {
    return "aeiou".indexOf(entityName.trim().toLowerCase(Locale.ROOT).charAt(0)) >= 0;
  }

  /**
   * The custom check meta for the {@link Hitbox} check
   *
   * @since 14.5.8
   */
  public static class HitboxMeta extends CheckCustomMetadata {
    private int acknowledgedRespawns;
    public int flyingPacketCounter = 0;
    public List<Action> queuedActions = new ArrayList<>();
    public Position lastPosition;
    public long lastReachDetection = 0;
  }

  /**
   * The attack stored to be processed after a movement packet was sent by the client
   *
   * @since 14.5.8
   */
  public static class Attack extends Action {
    // Two 0.5625 pushes and a possible 0.25 finishing push on 1.8, plus the pick margin.
    private static final double PISTON_REACH_ALLOWANCE = 1.5D;

    private final int entityId;
    private final Entity target;
    private final BoundingBox targetHitbox;
    private final List<Entity.EntityPositionContext> targetHistory;
    private final boolean useAlternativeY;
    private final Raytracing.EyeHeights eyes;
    private final boolean targetSynchronized;
    private final boolean pistonExempt;
    private final Position origin;
    private final long pendingFeedbackPackets;
    private final Pose playerPose;
    private final double maximumReach;
    private final @Nullable ItemAttackRay itemRay;
    private final boolean reachKnown;
    private final String handDescription;
    private final long timestamp = System.currentTimeMillis();

    public Attack(
      int entityId, long pendingFeedbackPackets,
      Pose playerPose, User user
    ) {
      this(entityId, user.meta().connection().clientEntityById(entityId), pendingFeedbackPackets, playerPose, user);
    }

    private Attack(int entityId, Entity target, long pendingFeedbackPackets, Pose playerPose, User user) {
      super(null);
      this.entityId = entityId;
      this.target = target;
      // The client picks before ticking remote entities. Keep the geometry until the click's rotation arrives.
      this.useAlternativeY = user.meta().protocol().emptyFlyingPacketsAreExplicitlySent();
      this.targetHitbox = target == null ? null : target.reachHitbox(useAlternativeY);
      this.targetHistory = target == null ? Collections.emptyList() : target.positionHistory.snapshotNewestFirst();
      this.eyes = new Raytracing.EyeHeights(user, playerPose);
      this.targetSynchronized = target != null && target.clientSynchronized;
      this.origin = user.meta().movement().position();
      this.pendingFeedbackPackets = pendingFeedbackPackets;
      this.playerPose = playerPose;
      InventoryMetadata inventory = user.meta().inventory();
      PlayerInventory items = inventory.playerInventory();
      boolean supportsItemReach = user.protocolVersion() >= ProtocolVersions.VER_1_21_11;
      boolean debugReach = user.receives(MessageChannel.DEBUG_REACH);
      AttackRange current;
      synchronized (items) {
        current = supportsItemReach ? items.mainHandAttackRange() : AttackRange.STANDARD;
        this.handDescription = debugReach ? describeHand(items) : "";
      }
      AttackRange previous = supportsItemReach ? inventory.previousSpearThisTick() : null;
      this.reachKnown = current != null;
      double baseReach = Raytracing.reachDistanceOf(user);
      this.itemRay = ItemAttackRay.capture(user, current, previous, baseReach);
      this.maximumReach = itemRay == null ? baseReach : itemRay.maximumReach(user.meta().movement().rotationPitch);
      this.pistonExempt = reachKnown && target != null && target.pistonPositionUncertain()
        && withinPistonReach(user.meta().movement().eyeHeight(playerPose));
    }

    private boolean withinPistonReach(double eyeHeight) {
      Position eye = origin.add(0, eyeHeight, 0);
      double limit = maximumReach + PISTON_REACH_ALLOWANCE;
      return eye.distanceSquared(
        MathHelper.minmax(targetHitbox.minX, eye.getX(), targetHitbox.maxX),
        MathHelper.minmax(targetHitbox.minY, eye.getY(), targetHitbox.maxY),
        MathHelper.minmax(targetHitbox.minZ, eye.getZ(), targetHitbox.maxZ)
      ) <= limit * limit;
    }

    boolean pistonExempt() {
      return pistonExempt;
    }

    public int entityId() {
      return entityId;
    }

    Raytrace raytrace(User user, float expansion) {
      return raytrace(user, origin, targetHitbox, expansion);
    }

    Raytrace traceHistory(User user, Position from, int maxEntriesBack, Raytrace best) {
      for (int i = 0; i < targetHistory.size() && i <= maxEntriesBack; i++) {
        Entity.EntityPositionContext snapshot = targetHistory.get(i);
        for (int step = 0; step <= snapshot.newPosRotationIncrements; step++) {
          BoundingBox box = target.historicalHitbox(snapshot, step, useAlternativeY);
          Raytrace result = raytrace(user, from, box, 0.13f);
          if (result.withinReach(maximumReach)) {
            return result;
          }
          if (result.reach() < best.reach()) {
            best = result;
          }
        }
      }
      return best;
    }

    private Raytrace raytrace(User user, Position from, BoundingBox hitbox, float expansion) {
      if (itemRay != null) {
        return itemRay.trace(user, hitbox, from, eyes, expansion);
      }
      MovementMetadata movement = user.meta().movement();
      return Raytracing.doubleMDFBlockConstraintEntityRaytrace(
        user, hitbox, from.getX(), from.getY(), from.getZ(),
        movement.lastRotationYaw % 360f, movement.rotationYaw % 360f, movement.rotationPitch,
        expansion, user.protocolVersion() < 314, maximumReach, eyes
      );
    }

    public long pendingFeedbackPackets() {
      return pendingFeedbackPackets;
    }

    boolean reachKnown() {
      return reachKnown;
    }

    double maximumReach() {
      return maximumReach;
    }

    private double maximumReachAtPitch(float pitch) {
      return itemRay == null ? maximumReach : itemRay.maximumReach(pitch);
    }

    private String limitLabel() {
      return usedPreviousSpearReach() ? "  Pick estimate " : "  Limit ";
    }

    double hitboxMargin() {
      return itemRay == null ? 0 : itemRay.hitboxMargin();
    }

    boolean usedPreviousSpearReach() {
      return itemRay != null && itemRay.usesPreviousSpearReach();
    }

    private static String describeHand(PlayerInventory items) {
      String name = "unknown hand";
      if (items.hasCertainMainHand()) {
        ItemStack hand = items.equipped(EquipmentSlot.MAIN_HAND);
        name = hand == null ? "empty hand" : hand.type().path().replace('_', ' ');
      }
      return name + ChatColor.GRAY + " (slot " + items.selectedHotbarSlot() + ")";
    }

    public long delay() {
      return System.currentTimeMillis() - timestamp;
    }

    public Pose pose() {
      return playerPose;
    }
  }

  public static class Action {
    @Nullable Runnable replay;

    Action(@Nullable Runnable replay) {
      this.replay = replay;
    }

    public boolean shouldResend() {
      return replay != null;
    }

    void replayIfHeld() {
      if (replay != null) {
        replay.run();
      }
    }
  }

  /**
   * Used to evaluate a {@link Raytrace} for applying violation levels to a {@link Player}
   *
   * @author Lennox
   * @since 14.5.8
   */
  public enum RaytraceResult {
    VALID(ChatColor.GREEN + "Within reach", e -> 0),
    REACH(ChatColor.RED + "Out of reach", e -> 20),
    MISS(ChatColor.GOLD + "Miss", e -> e != null && e.typeData().isLivingEntity() ? 4 : 0);

    private final String debugLabel;
    private final Function<Entity, Integer> entityToVLIncrease;

    RaytraceResult(String debugLabel, Function<Entity, Integer> entityToVLIncrease) {
      this.debugLabel = debugLabel;
      this.entityToVLIncrease = entityToVLIncrease;
    }

    public int baseVLForAttack(Entity attacked) {
      return entityToVLIncrease.apply(attacked);
    }

    /**
     * Evaluates a {@link RaytraceResult} based off a given {@link Raytrace} and block reach limit
     *
     * @param raytrace The raytrace
     * @param limit    The reach limit
     * @return The result
     * @since 14.5.8
     */
    public static RaytraceResult of(Raytrace raytrace, double limit) {
      if (raytrace.missed()) {
        return MISS;
      } else if (!raytrace.withinReach(limit)) {
        return REACH;
      } else {
        return VALID;
      }
    }
  }
}

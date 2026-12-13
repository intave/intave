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
import de.jpx3.intave.access.player.trust.TrustFactor;
import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.check.CheckStatistics;
import de.jpx3.intave.check.CheckViolationLevelDecrementer;
import de.jpx3.intave.check.MetaCheck;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.diagnostic.LatencyStudy;
import de.jpx3.intave.diagnostic.message.DebugBroadcast;
import de.jpx3.intave.diagnostic.message.MessageCategory;
import de.jpx3.intave.diagnostic.message.MessageSeverity;
import de.jpx3.intave.klass.Lookup;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.feedback.FeedbackAnalysis;
import de.jpx3.intave.module.feedback.FeedbackAnalysis.FeedbackAnalysisMeta.LatencyInfo;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.mitigate.AttackNerfStrategy;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.module.tracker.entity.EntityTracker;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.module.violation.ViolationContext;
import de.jpx3.intave.packet.contract.immutable.ArmSwing;
import de.jpx3.intave.packet.contract.immutable.BlockDigPacket;
import de.jpx3.intave.packet.contract.immutable.ClientTickEndPacket;
import de.jpx3.intave.packet.contract.immutable.EntityInteraction;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerMovement;
import de.jpx3.intave.packet.event.PacketEvent;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.*;
import de.jpx3.intave.world.raytrace.Raytrace;
import de.jpx3.intave.world.raytrace.Raytracing;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.Method;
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
  private static final char[] VOCALS = "aeiou".toCharArray();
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

  @OnReceive(priority = LAST)
  public void receiveUseEntityPacket(User user, Cancellable cancellable, EntityInteraction packet, PacketEvent event) {
    if (packet.action() == ATTACK) {
      AbilityMetadata abilities = user.meta().abilities();
      MovementMetadata movement = user.meta().movement();
      List<Action> pendingActions = metaOf(user).queuedActions;
      int entityId = packet.entityId();
      Entity entity = EntityTracker.entityByIdentifier(user, entityId);
      boolean debugReach = user.receives(MessageChannel.DEBUG_REACH);
      // Allow attacks on invalid entity states
      if (entity == null
        || entity instanceof Entity.Destroyed
        || entity.isInVehicle() || !entity.isEntityAlive()
        || abilities.unsynchronizedHealth <= 0
        || abilities.inGameModeIncludePending(GameMode.SPECTATOR)
      ) {
        if (debugReach) {
          String reason = entity == null ? "target not tracked"
            : entity instanceof Entity.Destroyed ? "target destroyed"
            : entity.isInVehicle() ? "target in vehicle"
            : !entity.isEntityAlive() ? "target not alive"
            : abilities.unsynchronizedHealth <= 0 ? "player not alive"
            : "spectator mode";
          Attack snapshot = new Attack(entityId, entity, entity == null ? 0 : entity.pendingFeedbackPackets(), movement.pose(), user);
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
        preliminary = attack.raytrace(user, computeExpansionFor(user, true));
        allowImmediately = preliminary.reach() <= attack.maximumReach();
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
      boolean resendLater = !allowImmediately || !pendingPushable;
      if (resendLater) {
        if (pendingPushable) {
          attack.replay = user.binding().replayTaskFor(event.packet());
        }
        cancellable.setCancelled(true);
      }
      if (user.receives(MessageChannel.DEBUG_PACKET_HOLD)) {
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
          .forUser(user).withMessage("attacked too many entities at once")
          .withDetails("queued " + pendingActions.size() + " attacks")
          .withVL(0)
          .appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
          .build();
        Modules.violationProcessor().processViolation(violation);
      }
    }
  }

  @OnReceive
  public void receiveStab(User user, BlockDigPacket packet) {
    if (packet.action() != STAB || !user.receives(MessageChannel.DEBUG_REACH)) {
      return;
    }

    Attack attack = new Attack(-1, 0, user.meta().movement().pose(), user);
    user.sendMessage(REACH_PREFIX + ChatColor.AQUA + "Spear jab" + ChatColor.GRAY
      + "  Server selects targets" + reachSnapshotDetails(user, attack));
  }

  private String reachTarget(int entityId) {
    return ChatColor.GRAY + "  Target " + ChatColor.WHITE + "#" + entityId;
  }

  private String reachSnapshotDetails(User user, Attack attack) {
    ItemStack heldItem = user.meta().inventory().heldItem();
    String item = heldItem == null || heldItem.getType() == Material.AIR ? "empty hand"
      : heldItem.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
    double base = Raytracing.reachDistanceOf(user);
    String limit = attack.reachKnown() ? formatDouble(attack.maximumReach(), 4) : "unknown";
    return ChatColor.WHITE + "  " + item + ChatColor.GRAY + " (slot " + user.meta().inventory().handSlot() + ")"
      + ChatColor.GRAY + "  Limit " + ChatColor.WHITE + limit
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
    HitboxMeta meta = metaOf(user);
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

    HitboxMeta meta = metaOf(user);
    AbilityMetadata abilities = user.meta().abilities();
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
        float entityHealth = abilities.unsynchronizedHealth;
        Entity attackedEntity = EntityTracker.entityByIdentifier(user, pendingAttack.entityId);

        if (user.receives(MessageChannel.DEBUG_PACKET_HOLD)) {
          if (pendingAttack.shouldResend()) {
            user.sendMessage("%PH " + ChatColor.YELLOW + "Processing ATTACK at " + (System.currentTimeMillis() % 1000));
          }
        }

        // Once again ignore invalid entity states to make sure nothing is processed wrongly
        if (entityHealth <= 0
          || attackedEntity == null
          || attackedEntity instanceof Entity.Destroyed
          || attackedEntity != pendingAttack.target
          || (attackedEntity.hasTypeData() && attackedEntity.typeData().isFireball())
        ) {
          String reason = entityHealth <= 0 ? "player no longer alive"
            : attackedEntity == null ? "target no longer tracked"
            : attackedEntity instanceof Entity.Destroyed ? "target destroyed"
            : attackedEntity != pendingAttack.target ? "target replaced"
            : "fireball target";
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
            processAttackRaytraceFor(user, attackedEntity, pendingAttack, computeExpansionFor(user, false));
          }
        } else {
          debugReachSkipped(user, pendingAttack.entityId(), "entity position timed out");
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
        .withMessage("attacked player position too old")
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

    FeedbackAnalysis feedbackAnalysis = Modules.feedbackAnalysis();
    long discrepancyInMs = feedbackAnalysis.entityLatencyDiscrepancy(user);
    if (discrepancyInMs > 50 && ticksOverLimit >= 0) {
      double general = feedbackAnalysis.generalLatency(user);
      double combat = feedbackAnalysis.entityNearLatency(user);

      if (Math.abs(general - combat) > 75) {
        Violation violation = Violation.builderFor(Hitbox.class)
          .forPlayer(player).withCustomThreshold("timeout")
          .withVL(2)
          .withMessage("has different combat/idle latency")
          .withDetails(((int)general) + "ms to " + ((int)combat) + "ms combat")
          .appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
          .build();
        ViolationContext violationContext = Modules.violationProcessor().processViolation(violation);
        double after = violationContext.violationLevelAfter();
        if (after > 30) {
          entityHasTimedOut = true;
          user.nerf(AttackNerfStrategy.CANCEL, "67");
        }
      }

    }

    // protection 4: long-term protection
    List<LatencyInfo> suspiciousLatencies = feedbackAnalysis.suspiciousLatencies(user);
    if (!suspiciousLatencies.isEmpty() /*&& ticksOverLimit >= 0*/) {
      Comparator<LatencyInfo> comp = Comparator.comparing(LatencyInfo::latency);
      // sort, highest first
      suspiciousLatencies.sort(comp.reversed());
      suspiciousLatencies.removeIf(latencyInfo -> System.currentTimeMillis() - latencyInfo.issued() > 3000);

      if (!suspiciousLatencies.isEmpty()) {
        String entityName = attackedEntity.entityName();
        LatencyInfo mostSuspiciousLatency = suspiciousLatencies.get(0);
        boolean faring = mostSuspiciousLatency.faring();
        long highest = mostSuspiciousLatency.latency();
        double mean = feedbackAnalysis.meanLatency(user);
        double stdDev = feedbackAnalysis.stdDev(user);
        double zScore = (highest - mean) / stdDev;
        boolean frequencyMismatch = feedbackAnalysis.recentlyDetectedForFreqMisrep(user);
        double addedVl = (zScore > 4.5 ? 1 : 0.5);
        if (frequencyMismatch) {
          addedVl += 0.5;
        }
        if (faring) {
          addedVl += 0.25;
        }
        violationLevel.backtrackVL = Math.min(violationLevel.backtrackVL + addedVl, 13);
        if (violationLevel.backtrackVL > 3) {
          String extras = ((faring || frequencyMismatch) ? ", " : "") + (faring ? "f" : "") + (frequencyMismatch ? "m-"+feedbackAnalysis.lastFreqMisrepMessage(user).replace(" ", "") : "");
          // Message: attacked expired position of <entity>
          // Details: Latency ~ N(μ, σ²) shows attack outlier probability of <probability>%
          Violation violation = Violation.builderFor(Hitbox.class)
            .forPlayer(player).withCustomThreshold("timeout")
            .withVL((violationLevel.backtrackVL - 3) * 0.5)
            .withMessage("delayed " + entityName.toLowerCase(Locale.ROOT) + " movement packets")
//            .withDetails("N("+((int)highest)+" | " + ((int)mean) + ", " + ((int)stdDev) + ") = " + formatDouble(latencyProbability * 100, 9) + "%")
//            .withDetails(((int) highest) + "ms unlikely: " + formatDouble(latencyProbability * 100, 9) + "%")
            .addGranular("EXPR", "N("+((int)highest)+" | " + ((int)mean) + ", " + ((int)stdDev) + ")")
            .addGranular("PROB", formatDouble(feedbackAnalysis.latencyProbability(user, highest) * 100, 12))
            .addGranular("FREQ", feedbackAnalysis.recentlyDetectedForFreqMisrep(user) ? feedbackAnalysis.lastFreqMisrepMessage(user) : "NONE")
            .withDetails(((int) highest) + ", "+((int) mean) + ", " + ((int) stdDev) + " = " + formatDouble(zScore, 2) + extras)
            .appendFlags(DISPLAY_IN_ALL_VERBOSE_MODES)
            .build();

          boolean certain = faring && frequencyMismatch;

          ViolationContext violationContext = Modules.violationProcessor().processViolation(violation);
          double after = violationContext.violationLevelAfter();

          if (certain && after > 5) {
            entityHasTimedOut = true;
            violationLevel.lastBacktrackHitCancelRequest = System.currentTimeMillis();
            user.nerf(AttackNerfStrategy.CANCEL, "BCKTRK");
          }
          if (after > 30 /*&& !IntaveControl.GOMME_MODE*/) {
            entityHasTimedOut = true;
            violationLevel.lastBacktrackHitCancelRequest = System.currentTimeMillis();
            user.nerf(AttackNerfStrategy.CANCEL, "67");
          }

          violationLevel.lastBacktrackVLChange = System.currentTimeMillis();
        }
      }
      suspiciousLatencies.clear();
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
    if (lowestRaytrace.reach() > attack.maximumReach()) {
      int maxEntriesBack = trustFactorSetting("pending-allowance", user.player())
        + (int) MathHelper.minmax(0, LatencyStudy.cachedAverage(), 20);
      lowestRaytrace = attack.traceHistory(user, attack.origin, maxEntriesBack, lowestRaytrace);
      if (lowestRaytrace.reach() > attack.maximumReach()) {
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
    double maximumReach = attack.maximumReach();
    meta.attack().setLastReach(raytrace.reach());
    RaytraceResult result = RaytraceResult.of(raytrace, maximumReach);
    if (user.receives(MessageChannel.DEBUG_REACH)) {
      String measured = "";
      if (!raytrace.missed()) {
        measured = ChatColor.WHITE + "  " + formatDouble(raytrace.reach(), 4) + " blocks";
        Modules.debugBoxes().recordReach(user, raytrace.reach());
      }
      user.sendMessage(REACH_PREFIX + result.debugLabel + measured + reachTarget(attack.entityId())
        + ChatColor.GRAY + "  Limit " + ChatColor.WHITE + formatDouble(maximumReach, 4)
        + ChatColor.GRAY + "  Expansion " + ChatColor.WHITE + formatDouble(expansion, 4)
        + ChatColor.GRAY + "  Delay " + ChatColor.WHITE + attack.delay() + " ms"
        + (estimated ? ChatColor.GOLD + "  Estimated" : ""));
    }
    int vl = calculateVlFor(user, raytrace, result, attacked, expansion, estimated);
    String estimationSuffix = estimated ? " (estimated)" : "";
    String message, details, thresholdKey, sibyl;
    double reach;
    boolean resendAllowed = attack.shouldResend();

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
        message = String.format(
          "attacked %s %s out of sight %s",
          resolveArticle(entityName), entityName.toLowerCase(), estimationSuffix
        );
        details = "missed hit";
        granular.put("TYPE", "MISS");
        granular.put("RAY_FROM", raytrace.from().toString());
        granular.put("RAY_TO", raytrace.to() == null ? "null" : raytrace.to().toString());
        granular.put("POSE", attack.pose() + "");
        granular.put("AFTER_POSE", user.meta().movement().pose().name());

        thresholdKey = "applicable-thresholds.hitbox";
        sibyl = String.format(
          "%s/%d missed hit on %s",
          player.getName(), user.protocolVersion(), entityName.toLowerCase()
        );
        metaOf(user).lastReachDetection = System.currentTimeMillis();
        reach = 10;
        break;
      }
      case REACH: {
        String displayReach = formatDouble(raytrace.reach(), 4);
        message = String.format(
          "attacked %s %s from too far away %s",
          resolveArticle(entityName), entityName.toLowerCase(), estimationSuffix
        );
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
        sibyl = String.format(
          "%s/%d attacked %s from %s",
          player.getName(), user.protocolVersion(), entityName.toLowerCase(), displayReach
        );
        reach = raytrace.reach();
        metaOf(user).lastReachDetection = System.currentTimeMillis();
        break;
      }
      default: {
        hitboxDecrementer.decrement(user, VL_DECREMENT_PER_ATTACK);
        reachDecrementer.decrement(user, VL_DECREMENT_PER_ATTACK);
        if (raytrace.reach() > 2.8 && user.meta().punishment().nerferOfType(AttackNerfStrategy.CANCEL_FIRST_HIT).active()) {
          resendAllowed = false;
        }
        // Redirect if resend is allowed
        if (resendAllowed) {
          attack.replayIfHeld();
        }
        return;
      }
    }

    granular.put("s/c v", MinecraftVersion.current().getVersion() + " / " + user.protocolVersion());
    DebugBroadcast.broadcast(player, MessageCategory.ATRAFLT, MessageSeverity.HIGH, sibyl, sibyl);
    Violation violation = Violation.builderFor(Hitbox.class)
      .forPlayer(player).withMessage(message).withDetails(details)
      .withCustomThreshold(thresholdKey).withVL(vl)
      .withGranulars(granular)
      .withPlaceholder("reach", formatDouble(reach, 4))
      .appendFlags(estimated ? DONT_PROCESS_VIOSTAT : 0)
      .build();
    ViolationContext violationContext = Modules.violationProcessor().processViolation(violation);
    // Apply damage cancel after 50 VL
    if (violationContext.violationLevelAfter() > 50 && !estimated) {
      // dmc3
      user.nerf(AttackNerfStrategy.CRITICALS, "3");
      user.nerf(AttackNerfStrategy.BURN_LONGER, "3");
      user.nerf(AttackNerfStrategy.BLOCKING, "3");
    }
    // Only allow attack if player has bypass trust-factor
    if (user.trustFactor().atLeast(TrustFactor.BYPASS)) {
      if (resendAllowed) {
        attack.replayIfHeld();
      }
      statisticApply(user, CheckStatistics::increasePasses);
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

  /**
   * Computes the hit box expansion for the player
   *
   * @param user The user which is used to compute the expansion
   * @return The expansion
   */
  private float computeExpansionFor(User user, boolean isPre) {
    MetadataBundle meta = user.meta();
    ProtocolMetadata clientData = meta.protocol();
	  HitboxMeta hitboxMeta = metaOf(user);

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

  /**
   * Resolves what article to use for a given entity name
   *
   * @param entityName The entity name
   * @return The article
   * @since 14.5.8
   */
  private String resolveArticle(String entityName) {
    char c = entityName.trim().toLowerCase(Locale.ROOT).toCharArray()[0];
    boolean isVocal = false;
    for (char vocal : VOCALS) {
      if (vocal == c) {
        isVocal = true;
        break;
      }
    }
    return isVocal ? "an" : "a";
  }

  /**
   * The custom check meta for the {@link Hitbox} check
   *
   * @since 14.5.8
   */
  public static class HitboxMeta extends CheckCustomMetadata {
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
    private static final MinecraftVersion COMPONENT_VERSION = new MinecraftVersion("1.21.11");
    private static boolean warned;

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
    private final double hitboxMargin;
    private final boolean reachKnown;
    private final boolean usedPreviousSpearReach;
    private final long timestamp = System.currentTimeMillis();

    public Attack(
      int entityId, long pendingFeedbackPackets,
      Pose playerPose, User user
    ) {
      this(entityId, EntityTracker.entityByIdentifier(user, entityId), pendingFeedbackPackets, playerPose, user);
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
      double[] currentReach = resolveReach(user, inventory.heldItem());
      ItemStack previousSpear = inventory.previousSpearThisTick();
      boolean supportsItemReach = user.protocolVersion() >= ProtocolMetadata.VER_1_21_11
        && !COMPONENT_VERSION.below();
      double[] previousReach = previousSpear != null && supportsItemReach
        ? resolveReach(user, previousSpear) : null;
      this.usedPreviousSpearReach = usesPreviousReach(currentReach, previousReach);
      double[] reach = usedPreviousSpearReach ? previousReach : currentReach;
      this.reachKnown = reach != null;
      this.maximumReach = reachKnown ? reach[0] : 0.0D;
      this.hitboxMargin = reachKnown ? reach[1] : 0.0D;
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
          if (result.reach() <= maximumReach) return result;
          if (result.reach() < best.reach()) best = result;
        }
      }
      return best;
    }

    private Raytrace raytrace(User user, Position from, BoundingBox hitbox, float expansion) {
      MovementMetadata movement = user.meta().movement();
      return Raytracing.doubleMDFBlockConstraintEntityRaytrace(
        user.player(), hitbox, from.getX(), from.getY(), from.getZ(),
        movement.lastRotationYaw % 360f, movement.rotationYaw % 360f, movement.rotationPitch,
        Math.max(expansion, hitboxMargin), user.protocolVersion() < 314, maximumReach, eyes
      );
    }

    public long pendingFeedbackPackets() {
      return pendingFeedbackPackets;
    }

    private boolean reachKnown() {
      return reachKnown;
    }

    double maximumReach() {
      return maximumReach;
    }

    double hitboxMargin() {
      return hitboxMargin;
    }

    boolean usedPreviousSpearReach() {
      return usedPreviousSpearReach;
    }

    static boolean usesPreviousReach(double[] currentReach, double[] previousReach) {
      return previousReach != null && (currentReach == null || previousReach[0] > currentReach[0]);
    }

    public long delay() {
      return System.currentTimeMillis() - timestamp;
    }

    public Pose pose() {
      return playerPose;
    }

    private static double[] resolveReach(User user, ItemStack heldItem) {
      double normalReach = Raytracing.reachDistanceOf(user);
      if (user.protocolVersion() < ProtocolMetadata.VER_1_21_11
        || COMPONENT_VERSION.below()) {
        return new double[]{normalReach, 0.0D};
      }

      if (heldItem == null || heldItem.getAmount() <= 0 || heldItem.getType() == Material.AIR) {
        return new double[]{normalReach, 0.0D};
      }

      try {
        Object component = ComponentAccess.attackRangeOf(heldItem);
        if (component == null) {
          return new double[]{normalReach, 0.0D};
        }
        boolean creative = user.meta().abilities().inGameMode(GameMode.CREATIVE);
        Method maximumMethod = creative ? ComponentAccess.MAX_CREATIVE_RANGE : ComponentAccess.MAX_RANGE;
        double maximum = ((Number) maximumMethod.invoke(component)).doubleValue();
        double margin = ((Number) ComponentAccess.HITBOX_MARGIN.invoke(component)).doubleValue();
        if (!Double.isFinite(maximum) || !Double.isFinite(margin)) {
          return null;
        }
        maximum = Math.max(0.0D, Math.min(64.0D, maximum));
        margin = Math.max(0.0D, Math.min(1.0D, margin));
        return new double[]{maximum + margin, margin};
      } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
        warnOnce(exception);
        return null;
      }
    }

    private static synchronized void warnOnce(Throwable exception) {
      if (!warned) {
        warned = true;
        IntaveLogger.logger().warn("Unable to read item attack range; skipping uncertain attack raytraces: " + exception);
      }
    }

    private static final class ComponentAccess {
      private static final Method NATIVE_STACK;
      private static final Object ATTACK_RANGE;
      private static final Method GET;
      private static final Method MAX_RANGE;
      private static final Method MAX_CREATIVE_RANGE;
      private static final Method HITBOX_MARGIN;

      static {
        try {
          Class<?> craftStack = Lookup.craftBukkitClass("inventory.CraftItemStack");
          NATIVE_STACK = accessor(craftStack, "unwrap", "asNMSCopy", ItemStack.class);
          Class<?> nativeStack = NATIVE_STACK.getReturnType();
          ClassLoader loader = nativeStack.getClassLoader();
          Class<?> type = Class.forName("net.minecraft.core.component.DataComponentType", true, loader);
          Class<?> components = Class.forName("net.minecraft.core.component.DataComponents", true, loader);
          Class<?> range = Class.forName("net.minecraft.world.item.component.AttackRange", true, loader);
          ATTACK_RANGE = components.getField("ATTACK_RANGE").get(null);
          GET = nativeStack.getMethod("get", type);
          MAX_RANGE = accessor(range, "maxReach", "maxRange");
          MAX_CREATIVE_RANGE = accessor(range, "maxCreativeReach", "maxCreativeRange");
          HITBOX_MARGIN = range.getMethod("hitboxMargin");
        } catch (ReflectiveOperationException exception) {
          throw new IllegalStateException("Unable to resolve attack-range item component", exception);
        }
      }

      private static Object attackRangeOf(ItemStack stack) throws ReflectiveOperationException {
        return GET.invoke(NATIVE_STACK.invoke(null, stack), ATTACK_RANGE);
      }

      private static Method accessor(Class<?> type, String preferred, String fallback, Class<?>... parameters)
        throws NoSuchMethodException {
        try {
          return type.getMethod(preferred, parameters);
        } catch (NoSuchMethodException ignored) {
          return type.getMethod(fallback, parameters);
        }
      }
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
      double reach = raytrace.reach();
      if (raytrace.missed()) {
        return MISS;
      } else if (reach > limit) {
        return REACH;
      } else {
        return VALID;
      }
    }
  }
}

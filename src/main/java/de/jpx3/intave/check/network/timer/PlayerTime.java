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

package de.jpx3.intave.check.network.timer;

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.annotate.DispatchTarget;
import de.jpx3.intave.check.CheckStatistics;
import de.jpx3.intave.check.CheckViolationLevelDecrementer;
import de.jpx3.intave.check.MetaCheckPart;
import de.jpx3.intave.check.network.Timer;
import de.jpx3.intave.executor.task.Tasks;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.correction.Correction;
import de.jpx3.intave.module.correction.CorrectionContext;
import de.jpx3.intave.module.correction.CorrectionType;
import de.jpx3.intave.module.feedback.EmptyFeedbackCallback;
import de.jpx3.intave.module.feedback.FeedbackOptions;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.module.mitigate.AttackNerfStrategy;
import de.jpx3.intave.module.violation.Violation;
import de.jpx3.intave.module.violation.ViolationContext;
import de.jpx3.intave.packet.contract.immutable.ClientTickEndPacket;
import de.jpx3.intave.packet.contract.immutable.JoinGamePacket;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.PositionMoveRotation;
import de.jpx3.intave.share.Relative;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.AbilityMetadata;
import de.jpx3.intave.user.meta.CheckCustomMetadata;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import de.jpx3.intave.version.ProtocolVersions;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;

import java.util.Map;
import java.util.function.LongSupplier;

import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.math.MathHelper.formatDouble;
import static de.jpx3.intave.packet.ListenerPriority.LAST;
import static de.jpx3.intave.packet.ListenerPriority.NORMAL;
import static de.jpx3.intave.packet.ListenerStage.AFTER;

public class PlayerTime extends MetaCheckPart<Timer, PlayerTime.PlayerTimeMeta> {
  static final long TICK_NANOS = 50_000_000L;
  private static final long MAX_LEAD_NANOS = 49_000_000L;
  private static final long FLAG_CORRECTION_NANOS = 10_000_000L;
  private static final long DECAY_DELAY_MILLIS = 10_000L;
  private static final long ATTACK_CANCEL_MILLIS = 600L;
  private static final long DEFAULT_CANCEL_MILLIS = 500L;
  private static final long DEFAULT_CANCEL_THRESHOLD = 10;

  private final CheckViolationLevelDecrementer decrementer;
  private final LongSupplier nanoTime;

  public PlayerTime(Timer parentCheck) {
    this(parentCheck, System::nanoTime);
    Tasks.periodicNamed("PlayerTime.transactionQueue", () ->
      UserRepository.applyOnOnlineUsers(user -> sendHeartbeat(user, metaOf(user), nanoTime.getAsLong())),
      0, 1
    ).startAsync();
  }

  PlayerTime(Timer parentCheck, LongSupplier nanoTime) {
    super(parentCheck, PlayerTimeMeta.class);
    this.decrementer = parentCheck.decrementer();
    this.nanoTime = nanoTime;
  }

  void sendHeartbeat(User user, PlayerTimeMeta timer, long sentAt) {
    Binding binding;
    try {
      binding = user.binding();
    } catch (IllegalStateException unavailable) {
      // Connections open before enable can lack handlers. Keep the rest of the tick running.
      if (!timer.bindingFailureReported) {
        timer.bindingFailureReported = true;
        IntaveLogger.report("Cannot send timer feedback without a packet binding. Retrying next tick.", unavailable);
      }
      return;
    }
    timer.bindingFailureReported = false;
    binding.eventLoop().execute(() -> {
      // Bukkit can report a join while ViaVersion is still configuring the client.
      if (!binding.isActivePlayConnection()) {
        return;
      }
      Modules.feedback().synchronize(user, () -> acknowledgeHeartbeat(user, timer, sentAt));
    });
  }

  private void acknowledgeHeartbeat(User user, PlayerTimeMeta timer, long sentAt) {
    ProtocolMetadata protocol = user.meta().protocol();
    boolean reportsEveryTick = protocol.sendsClientTickEnd() || protocol.protocolVersion() == ProtocolVersions.VER_1_8;
    if (!reportsEveryTick && timer.gameJoinReceived) {
      // The queued limit can be one reply behind the heartbeat we just measured.
      timer.catchUp.recordReply(sentAt, nanoTime.getAsLong());
    }
    user.meta().connection().queueToNextTransaction(() -> {
      applyHeartbeatLimit(timer, reportsEveryTick);
      timer.queuedLimit = sentAt;
    });
  }

  private void applyHeartbeatLimit(PlayerTimeMeta timer, boolean reportsEveryTick) {
    long limit = timer.limitToBeApplied;
    if (limit <= timer.time) {
      return;
    }
    if (timer.gameJoinReceived && timer.time != -1) {
      timer.catchUp.recordAdvance(timer.time, limit, reportsEveryTick, nanoTime.getAsLong());
    }
    timer.time = limit;
  }

  @OnSend(priority = LAST)
  public void receiveLogin(User user, JoinGamePacket packet, PacketSendEvent event) {
    PlayerTimeMeta timer = metaOf(user);
    if (timer.time == -1) {
      timer.time = nanoTime.getAsLong();
    }
    timer.preTickPosition = null;
    timer.movedThisTick = false;
    Modules.feedback().synchronize(user, event, awaitJoinAcknowledgement(timer));
  }

  private EmptyFeedbackCallback awaitJoinAcknowledgement(PlayerTimeMeta timer) {
    int sequence = ++timer.joinSequence;
    timer.gameJoinReceived = false;
    timer.catchUp.resetForJoin(nanoTime.getAsLong());
    return () -> {
      if (sequence == timer.joinSequence) {
        timer.gameJoinReceived = true;
      }
    };
  }

  @BukkitEventSubscription
  public void on(PlayerJoinEvent join) {
    User user = userOf(join.getPlayer());
    metaOf(user).bukkitJoinTime = nanoTime.getAsLong();
  }

  @DispatchTarget
  public void receiveMovement(User user) {
    PlayerTimeMeta timer = metaOf(user);
    ensureJoinInitialized(user, timer);
    MovementMetadata movementData = user.meta().movement();
    timer.movedThisTick |= movementData.positionX != movementData.lastPositionX
      || movementData.positionY != movementData.lastPositionY
      || movementData.positionZ != movementData.lastPositionZ;
    if (user.meta().protocol().sendsClientTickEnd()) {
      if (timer.preTickPosition == null) {
        timer.preTickPosition = movementData.verifiedLastPosition();
      }
      return;
    }
    receiveTick(user, timer, false, movementData.verifiedLastPosition());
  }

  @OnReceive(stage = AFTER, priority = NORMAL)
  public void receiveClientTickEnd(User user, ClientTickEndPacket packet) {
    if (!user.meta().protocol().sendsClientTickEnd()) {
      return;
    }
    PlayerTimeMeta timer = metaOf(user);
    Position preTickPosition = timer.preTickPosition;
    timer.preTickPosition = null;
    ensureJoinInitialized(user, timer);
    Position setbackPosition = preTickPosition != null
      ? preTickPosition
      : user.meta().movement().verifiedLastPosition();
    receiveTick(user, timer, true, setbackPosition);
  }

  private void ensureJoinInitialized(User user, PlayerTimeMeta timer) {
    if (timer.time == -1) {
      long joined = timer.bukkitJoinTime;
      timer.time = joined == -1 ? nanoTime.getAsLong() : joined;
    }
    if (timer.joinSequence == 0 && timer.bukkitJoinTime != -1) {
      // If the wire login was missed, inbound play traffic confirms the client has entered PLAY.
      Modules.feedback().synchronize(user, awaitJoinAcknowledgement(timer));
    }
  }

  private void receiveTick(User user, PlayerTimeMeta timer, boolean fromClientTickEnd, Position setbackPosition) {
    boolean movedThisTick = timer.movedThisTick;
    timer.movedThisTick = false;
    if (!timer.gameJoinReceived) {
      return;
    }

    // Even excluded ticks confirm which heartbeat limit the next transaction can apply.
    timer.limitToBeApplied = timer.queuedLimit;
    long now = nanoTime.getAsLong();
    boolean teleport = user.meta().movement().ticksPast(TELEPORT) == 0;
    if (isExcluded(user, fromClientTickEnd) || (teleport && !fromClientTickEnd)) {
      timer.catchUp.reset(now);
      return;
    }
    if (teleport) {
      timer.time = timer.catchUp.teleportTick(timer.time, now);
      return;
    }

    if (!fromClientTickEnd && !user.meta().protocol().emptyFlyingPacketsAreExplicitlySent()) {
      timer.catchUp.recordMovement(now);
    }
    timer.time = timer.catchUp.adjustTick(timer.time + TICK_NANOS, now);
    long balance = timer.time - now;
    statisticApply(user, CheckStatistics::increaseTotal);

    if (balance > MAX_LEAD_NANOS) {
      flagTimer(user, timer, balance, fromClientTickEnd, setbackPosition);
      timer.time -= FLAG_CORRECTION_NANOS;
      return;
    }
    if (System.currentTimeMillis() - timer.lastTimerFlag > DECAY_DELAY_MILLIS) {
      decrementer.decrement(user, 0.005);
    }
    if (movedThisTick) {
      checkBlink(user, timer, balance, setbackPosition);
    }
    statisticApply(user, CheckStatistics::increasePasses);
  }

  private boolean isExcluded(User user, boolean fromClientTickEnd) {
    AbilityMetadata abilities = user.meta().abilities();
    return abilities.inGameModeIncludePending(GameMode.CREATIVE)
      || abilities.ignoringMovementPackets()
      || (fromClientTickEnd ? user.isDead() : user.meta().movement().isInVehicle());
  }

  private void flagTimer(User user, PlayerTimeMeta timer, long leadNanos, boolean fromClientTickEnd, Position setbackPosition) {
    double ticksAhead = leadNanos / (float) TICK_NANOS;
    Violation violation = Violation.builderFor(Timer.class).forUser(user)
      .withTranslatedMessage("violation.timer")
      .withDetails(formatDouble(ticksAhead, 2) + " ticks ahead")
      .withVL(Math.min(Math.max(ticksAhead * 3, 1), 5))
      .build();
    ViolationContext context = Modules.violationProcessor().processViolation(violation);
    if (!context.shouldCounterThreat()) {
      return;
    }

    timer.lastTimerFlag = System.currentTimeMillis();
    statisticApply(user, CheckStatistics::increaseFails);
    if (!user.meta().movement().isInVehicle()) {
      setback(user, setbackPosition, "timer", !fromClientTickEnd);
    } else if (!fromClientTickEnd) {
      Correction correction = Correction.builderFor(Timer.class)
        .withType(CorrectionType.PACKET_CANCELLATION)
        .withReason("timer")
        .build();
      Modules.correctionProcessor().apply(user, correction, () -> user.meta().movement().invalidMovement = true);
    }
    if (context.violationLevelAfter() > 50) {
      user.nerfPermanently(AttackNerfStrategy.DMG_HIGH, Timer.class, "timer");
    }
  }

  private void checkBlink(User user, PlayerTimeMeta timer, long balance, Position setbackPosition) {
    int limit = parentCheck().blinkLimit();
    if (limit <= 0 || balance >= -limit * TICK_NANOS || timer.inTeleport
      || user.justJoined() || user.meta().abilities().probablyFlying()) {
      return;
    }

    timer.inTeleport = true;
    Modules.feedback().synchronize(user, () -> timer.inTeleport = false, FeedbackOptions.SELF_SYNCHRONIZATION);
    double ticksBehind = -balance / (float) TICK_NANOS;
    Violation violation = Violation.builderFor(Timer.class).forUser(user)
      .withTranslatedMessage("violation.ticks")
      .withDetails(formatDouble(ticksBehind, 2) + " ticks behind")
      .withVL(0)
      .build();
    Modules.violationProcessor().processViolation(violation);
    if (!user.meta().movement().isInVehicle()) {
      setback(user, setbackPosition, "blink", false);
    }
  }

  private void setback(User user, Position position, String reason, boolean invalidateMovement) {
    Correction correction = Correction.builderFor(Timer.class)
      .withType(CorrectionType.MOVEMENT_SETBACK)
      .withReason(reason)
      .build();
    CorrectionContext context = Modules.correctionProcessor().processCorrection(user, correction);
    if (context.isCancelled()) {
      return;
    }
    if (invalidateMovement) {
      user.meta().movement().invalidMovement = true;
    }
    user.teleport(PositionMoveRotation.withoutMotion(position, Rotation.zero()), Relative.RELATIVE_ROTATION, context::applied);
  }

  @BukkitEventSubscription(ignoreCancelled = true)
  public void receiveItemConsume(PlayerItemConsumeEvent event) {
    cancelOnPacketOverflow(event.getPlayer(), event, CorrectionType.ITEM_USE_PREVENTION, "consume");
  }

  @BukkitEventSubscription(ignoreCancelled = true)
  public void receiveBowShoot(EntityShootBowEvent event) {
    cancelOnPacketOverflow(event.getEntity(), event, CorrectionType.ITEM_USE_PREVENTION, "bow");
  }

  @BukkitEventSubscription(ignoreCancelled = true)
  public void receiveHealthUpdate(EntityRegainHealthEvent event) {
    cancelOnPacketOverflow(event.getEntity(), event, CorrectionType.HEALING_PREVENTION, "healing");
  }

  @BukkitEventSubscription(ignoreCancelled = true)
  public void receiveAttackUpdate(EntityDamageByEntityEvent event) {
    if (event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK) {
      cancelOnPacketOverflow(event.getDamager(), event, CorrectionType.ATTACK_PREVENTION, "attack");
    }
  }

  private void cancelOnPacketOverflow(Entity entity, Cancellable event, CorrectionType type, String reason) {
    if (!(entity instanceof Player) || event.isCancelled()) {
      return;
    }
    Player player = (Player) entity;
    User user = userOf(player);
    boolean attack = type == CorrectionType.ATTACK_PREVENTION;
    long threshold = attack ? trustFactorSetting("act", user) : DEFAULT_CANCEL_THRESHOLD;
    long delay = attack ? trustFactorSetting("acl", user) : DEFAULT_CANCEL_MILLIS;
    long sinceFlag = System.currentTimeMillis() - metaOf(user).lastTimerFlag;
    boolean overflow = sinceFlag < delay && violationLevelOf(user) > threshold;
    if (!overflow && !(attack && sinceFlag < ATTACK_CANCEL_MILLIS)) {
      return;
    }
    Correction correction = Correction.builderFor(Timer.class)
      .withType(type)
      .withReason(reason)
      .build();
    if (Modules.correctionProcessor().apply(user, correction, () -> event.setCancelled(true)) && overflow) {
      player.updateInventory();
    }
  }

  private double violationLevelOf(User user) {
    Map<String, Double> levels = user.meta().violationLevel().violationLevel.get(name().toLowerCase());
    return levels == null ? 0 : levels.get("thresholds");
  }

  public static class PlayerTimeMeta extends CheckCustomMetadata {
    private volatile boolean bindingFailureReported;
    private volatile long bukkitJoinTime = -1;
    private int joinSequence;
    private Position preTickPosition;
    private boolean movedThisTick;
    private final TickCatchUp catchUp = new TickCatchUp();

    public long time = -1;
    public long queuedLimit = System.nanoTime();
    public long limitToBeApplied = System.nanoTime();
    public boolean gameJoinReceived;
    public long lastTimerFlag;
    public boolean inTeleport;
  }
}

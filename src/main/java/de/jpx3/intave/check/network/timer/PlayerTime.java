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

package de.jpx3.intave.check.network.timer;

import de.jpx3.intave.annotate.DispatchTarget;
import de.jpx3.intave.check.CheckStatistics;
import de.jpx3.intave.check.CheckViolationLevelDecrementer;
import de.jpx3.intave.check.MetaCheckPart;
import de.jpx3.intave.check.network.Timer;
import de.jpx3.intave.executor.task.Tasks;
import de.jpx3.intave.module.Modules;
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
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.*;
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

import static de.jpx3.intave.check.movement.environment.MoveMetric.TELEPORT;
import static de.jpx3.intave.math.MathHelper.formatDouble;
import static de.jpx3.intave.packet.ListenerPriority.LAST;
import static de.jpx3.intave.packet.ListenerPriority.NORMAL;
import static de.jpx3.intave.packet.ListenerStage.AFTER;

public class PlayerTime extends MetaCheckPart<Timer, PlayerTime.PlayerTimeMeta> {
  private static final long DEFAULT_DELAY = 500;
  private static final long DEFAULT_THRESHOLD = 10;
  private final CheckViolationLevelDecrementer decrementer;

  public PlayerTime(Timer parentCheck) {
    super(parentCheck, PlayerTimeMeta.class);
    decrementer = parentCheck.decrementer();

    Tasks.periodicNamed("PlayerTime.transactionQueue", () ->
      UserRepository.applyOnOnlineUsers(user ->
        sendHeartbeat(user, metaOf(user), System.nanoTime()
      )
    ), 0, 1).startAsync();
  }

  static void sendHeartbeat(User user, PlayerTimeMeta timer, long tickTime) {
    Binding binding = user.binding();
    binding.eventLoop().execute(() -> {
      // Bukkit can report a join while ViaVersion is still configuring the client.
      if (!binding.isActivePlayConnection()) {
        return;
      }
      ConnectionMetadata connection = user.meta().connection();
      Modules.feedback().synchronize(user, () -> connection.queueToNextTransaction(() -> {
        long skipped = timer.limitToBeApplied - timer.time;
        if (skipped >= 50_000_000) {
          timer.catchUp = Math.min(timer.catchUp + skipped, 500_000_000);
          timer.lastSkip = System.nanoTime();
        }
        timer.time = Math.max(timer.time, timer.limitToBeApplied);
        timer.queuedLimit = tickTime;
      }));
    });
  }

  @OnSend(priority = LAST)
  public void receiveLogin(User user, JoinGamePacket packet, PacketSendEvent event) {
    PlayerTimeMeta timer = metaOf(user);
    if (timer.time == -1) {
      timer.time = System.nanoTime();
    }
    timer.preTickPosition = null;
    Modules.feedback().synchronize(user, event, awaitJoinAcknowledgement(timer));
  }

  private EmptyFeedbackCallback awaitJoinAcknowledgement(PlayerTimeMeta timer) {
    int sequence = ++timer.joinSequence;
    timer.gameJoinReceived = false;
    return () -> {
      if (sequence == timer.joinSequence) {
        timer.gameJoinReceived = true;
      }
    };
  }

  @BukkitEventSubscription
  public void on(PlayerJoinEvent join) {
    metaOf(join.getPlayer()).bukkitJoinTime = System.nanoTime();
  }

  @DispatchTarget
  public void receiveMovement(User user) {
    PlayerTimeMeta checkMeta = metaOf(user);
    ensureJoinInitialized(user, checkMeta);
    MovementMetadata movementData = user.meta().movement();
    if (user.meta().protocol().sendsClientTickEnd()) {
      if (checkMeta.preTickPosition == null) {
        checkMeta.preTickPosition = movementData.verifiedLastPosition();
      }
      return;
    }
    receiveTick(user, checkMeta, false, movementData.verifiedLastPosition());
  }

  @OnReceive(stage = AFTER, priority = NORMAL)
  public void receiveClientTickEnd(User user, ClientTickEndPacket packet) {
    if (!user.meta().protocol().sendsClientTickEnd()) {
      return;
    }
    PlayerTimeMeta checkMeta = metaOf(user);
    Position preTickPosition = checkMeta.preTickPosition;
    checkMeta.preTickPosition = null;
    ensureJoinInitialized(user, checkMeta);
    Position setbackPosition = preTickPosition != null
      ? preTickPosition
      : user.meta().movement().verifiedLastPosition();
    receiveTick(user, checkMeta, true, setbackPosition);
  }

  private void ensureJoinInitialized(User user, PlayerTimeMeta checkMeta) {
    if (checkMeta.time == -1) {
      long joined = checkMeta.bukkitJoinTime;
      checkMeta.time = joined == -1 ? System.nanoTime() : joined;
    }
    if (checkMeta.joinSequence == 0 && checkMeta.bukkitJoinTime != -1) {
      // If the wire login was missed, inbound play traffic confirms the client has entered PLAY.
      Modules.feedback().synchronize(user, awaitJoinAcknowledgement(checkMeta));
    }
  }

  private void receiveTick(User user, PlayerTimeMeta checkMeta, boolean fromClientTickEnd, Position setbackPosition) {
    Player player = user.player();
    MetadataBundle bundle = user.meta();
    MovementMetadata movementData = bundle.movement();
    AbilityMetadata abilityData = bundle.abilities();

    // We have to check if the player received the initial join packet due to proxies doing weird things
    if (!checkMeta.gameJoinReceived) {
      return;
    }
    // Exclude players in certain states such as creative, spectator or teleport
    boolean excluded = movementData.ticksPast(TELEPORT) == 0
      || abilityData.inGameModeIncludePending(GameMode.CREATIVE)
      || abilityData.ignoringMovementPackets()
      || (fromClientTickEnd ? player.isDead() : movementData.isInVehicle());
    if (excluded) {
      checkMeta.limitToBeApplied = checkMeta.queuedLimit;
      return;
    }

    checkMeta.time += 50_000_000; // allow constant 0.05ms clock error = give 1s every 2000s (33min)
    checkMeta.limitToBeApplied = checkMeta.queuedLimit;
    long diff = checkMeta.time - System.nanoTime();
    statisticApply(user, CheckStatistics::increaseTotal);

    int limit = 40_000_000;
    if (diff > limit && System.nanoTime() - checkMeta.lastSkip < 1_000_000_000) {
      long caughtUp = Math.min(diff - limit, checkMeta.catchUp);
      checkMeta.catchUp -= caughtUp;
      checkMeta.time -= caughtUp;
      diff -= caughtUp;
    }
    if (diff > limit) {
      double displayValue = diff / (50 * 1_000_000f);
      if (displayValue < 0.01) {
        displayValue = 0.01;
      }
      String balanceAsString = formatDouble(displayValue, 2);
      Violation violation = Violation.builderFor(Timer.class).forPlayer(player)
        .withMessage("moved too frequently")
        .withDetails(balanceAsString + " ticks ahead")
        .withVL(Math.min(Math.max(displayValue * 3f, 1), 5))
        .build();
      ViolationContext violationContext = Modules.violationProcessor().processViolation(violation);
      if (violationContext.shouldCounterThreat()) {
        checkMeta.lastTimerFlag = System.currentTimeMillis();
        if (!fromClientTickEnd) {
          movementData.invalidMovement = true;
        }
        statisticApply(user, CheckStatistics::increaseFails);
        if (!movementData.isInVehicle()) {
          user.teleport(setbackPosition);
        }
        if (violationContext.violationLevelAfter() > 50) {
          user.nerfPermanently(AttackNerfStrategy.DMG_HIGH, "timer");
        }
      }
      checkMeta.time -= 10_000_000;
      return;
    } else if (System.currentTimeMillis() - checkMeta.lastTimerFlag > 10000) {
      decrementer.decrement(user, 0.005);
    }
    int blinkLimit = parentCheck().blinkLimit();
    if (!checkMeta.inTeleport && !user.justJoined() && !abilityData.probablyFlying() && blinkLimit > 0 && diff < -Math.abs(blinkLimit * 50_000_000L)/*-2_500_000_000L*/) {
      checkMeta.inTeleport = true;
      Modules.feedback().synchronize(user, () -> checkMeta.inTeleport = false, FeedbackOptions.SELF_SYNCHRONIZATION);
      double displayValue = -diff / (50 * 1_000_000f);
      String balanceAsString = formatDouble(displayValue, 2);
      Violation violation = Violation.builderFor(Timer.class).forPlayer(player)
        .withMessage("is halting game ticks")
        .withDetails(balanceAsString + " ticks behind")
        .withVL(0)
        .build();
      Modules.violationProcessor().processViolation(violation);
      if (!movementData.isInVehicle()) {
        user.teleport(setbackPosition);
      }
    }
    statisticApply(user, CheckStatistics::increasePasses);
  }

  @BukkitEventSubscription
  public void receiveItemConsume(PlayerItemConsumeEvent event) {
    Player player = event.getPlayer();
    cancelOnPacketOverflow(player, event);
  }

  @BukkitEventSubscription
  public void receiveBowShoot(EntityShootBowEvent event) {
    Entity entity = event.getEntity();
    if (entity instanceof Player) {
      cancelOnPacketOverflow((Player) entity, event);
    }
  }

  @BukkitEventSubscription
  public void receiveHealthUpdate(EntityRegainHealthEvent event) {
    Entity entity = event.getEntity();
    if (entity instanceof Player) {
      cancelOnPacketOverflow((Player) entity, event);
    }
  }

  @BukkitEventSubscription
  public void receiveAttackUpdate(EntityDamageByEntityEvent event) {
    Entity entity = event.getDamager();
    if (entity instanceof Player && event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK) {
      Player player = (Player) entity;
      int attackCancelThreshold = trustFactorSetting("act", player);
      int attackCancelLength = trustFactorSetting("acl", player);
      cancelOnPacketOverflow(player, event, attackCancelThreshold, attackCancelLength);

      if ((System.currentTimeMillis() - metaOf(userOf(player)).lastTimerFlag) < 600) {
        event.setCancelled(true);
      }
    }
  }

  private void cancelOnPacketOverflow(Player player, Cancellable cancellable) {
    cancelOnPacketOverflow(player, cancellable, DEFAULT_THRESHOLD, DEFAULT_DELAY);
  }

  private void cancelOnPacketOverflow(Player player, Cancellable cancellable, long threshold, long delay) {
    User user = userOf(player);
    PlayerTimeMeta timerData = metaOf(user);
    long lastTimerFlag = timerData.lastTimerFlag;
    long msSinceFlag = System.currentTimeMillis() - lastTimerFlag;
    if (violationLevelOf(user) > threshold && msSinceFlag < delay) {
      cancellable.setCancelled(true);
      player.updateInventory();
    }
  }

  private double violationLevelOf(User user) {
    ViolationMetadata violationLevelData = user.meta().violationLevel();
    Map<String, Map<String, Double>> violationLevel = violationLevelData.violationLevel;
    String name = name().toLowerCase();
    if (!violationLevel.containsKey(name)) {
      return 0;
    }
    Map<String, Double> stringDoubleMap = violationLevel.get(name);
    return stringDoubleMap.get("thresholds");
  }

  public static class PlayerTimeMeta extends CheckCustomMetadata {
    private volatile long bukkitJoinTime = -1;
    private int joinSequence;
    private Position preTickPosition;
    public long time = -1;
    public long queuedLimit = System.nanoTime();
    public long limitToBeApplied = System.nanoTime();
    public boolean gameJoinReceived;
    public long lastTimerFlag;
    public long catchUp;
    public long lastSkip;
    public boolean inTeleport = false;
  }
}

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

package de.jpx3.intave.module.feedback;

import de.jpx3.intave.check.network.Timer;
import de.jpx3.intave.diagnostic.LatencyStudy;
import de.jpx3.intave.diagnostic.message.DebugBroadcast;
import de.jpx3.intave.diagnostic.message.MessageCategory;
import de.jpx3.intave.diagnostic.message.MessageSeverity;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.packet.contract.PacketType.Server;
import de.jpx3.intave.packet.contract.immutable.ConfigurationAckPacket;
import de.jpx3.intave.packet.contract.immutable.PrimaryEntityAddressed;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.event.PacketSubscription;
import de.jpx3.intave.share.GameMode;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.ConnectionMetadata;
import de.jpx3.intave.user.meta.MetadataBundle;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;

import static de.jpx3.intave.access.player.trust.TrustFactor.RED;
import static de.jpx3.intave.packet.CancellationPolicy.AUTOMATIC;
import static de.jpx3.intave.packet.ListenerPriority.FIRST;
import static de.jpx3.intave.packet.ListenerStage.BEFORE;
import static de.jpx3.intave.packet.contract.PacketType.Server.*;

public final class PacketDelayer extends Module {
  private static final Server[] DELAYABLE = {
    SPAWN_ENTITY, SPAWN_ENTITY_EXPERIENCE_ORB, SPAWN_ENTITY_LIVING, NAMED_ENTITY_SPAWN,
    SPAWN_ENTITY_PAINTING, SPAWN_ENTITY_WEATHER, ENTITY_LOOK, ENTITY_MOVE_LOOK,
    REL_ENTITY_MOVE, REL_ENTITY_MOVE_LOOK, ENTITY_POSITION_SYNC, ENTITY_DESTROY, ENTITY_STATUS, ENTITY_METADATA,
    UPDATE_ATTRIBUTES, BED,
    ENTITY_EQUIPMENT, ENTITY_HEAD_ROTATION, ENTITY_TELEPORT, ENTITY_VELOCITY, ADD_ENTITY_MOTION, ENTITY_SOUND,
    ENTITY_EFFECT, REMOVE_ENTITY_EFFECT, WORLD_PARTICLES, CUSTOM_SOUND_EFFECT, NAMED_SOUND_EFFECT,
    ANIMATION, CHAT_OUT, PLAYER_INFO, PLAYER_INFO_REMOVE
  };
  private final PacketSubscription subscription = PacketSubscription.mutable(FIRST, AUTOMATIC,
    (event, cancellation) -> enqueueOutgoingPackets((PacketSendEvent) event, cancellation));
  private boolean reverseBlink;
  private boolean reverseLag;
  private boolean lowTolerance;

  @Override
  public void enable() {
    Timer timer = plugin.checks().searchCheck(Timer.class);
    enable(timer.reverseBlink(), timer.reverseLag(), timer.lowToleranceMode());
  }

  void enable(boolean reverseBlink, boolean reverseLag, boolean lowTolerance) {
    PacketEventBus.removeListener(subscription);
    this.reverseBlink = reverseBlink;
    this.reverseLag = reverseLag;
    this.lowTolerance = lowTolerance;
    if (reverseBlink || reverseLag) {
      PacketEventBus.addListener(subscription, DELAYABLE);
    }
  }

  @Override
  public void disable() {
    PacketEventBus.removeListener(subscription);
  }

  @OnReceive(stage = BEFORE)
  public void leavePlay(User user, ConfigurationAckPacket packet) {
    ConnectionMetadata connection = user.meta().connection();
    connection.outboundPacketBuffer().clear();
    connection.delayedPackets = 0;
    connection.lastBlinkState = false;
    connection.blinkDeactivated = 0;
    connection.timestampRequiredForAttack = 0;
  }

  private void enqueueOutgoingPackets(PacketSendEvent event, Cancellable cancellation) {
    User user = event.user();
    if (user == null || !user.hasPlayer() || user.justJoined()) {
      return;
    }
    MetadataBundle meta = user.meta();
    ConnectionMetadata connection = meta.connection();
    OutboundPacketBuffer buffer = connection.outboundPacketBuffer();
    if (buffer.isReplay(event.packet())) {
      return;
    }
    Player player = user.player();
    switch (event.packetType()) {
      case ANIMATION:
      case ENTITY_STATUS:
      case ENTITY_METADATA:
      case BED:
      case UPDATE_ATTRIBUTES:
      case ENTITY_POSITION_SYNC:
      case ENTITY_TELEPORT:
      case ENTITY_VELOCITY:
      case ADD_ENTITY_MOTION:
        if (((PrimaryEntityAddressed) event.packet()).entityId() == player.getEntityId()) {
          return;
        }
        break;
      default:
        break;
    }

    long now = System.currentTimeMillis();
    long averagePing = LatencyStudy.pingAverage();
    long playerPing = connection.transactionPingAverage();
    long playerLatencyGain = playerPing - averagePing;
    boolean lowToleranceMode = lowTolerance && user.trustFactor().atOrBelow(RED);
    boolean significantPingGain = playerLatencyGain * (lowToleranceMode ? 1.5 : 1) > user.trustFactorSetting("timer.pg");
    boolean delayRequested = now - connection.lastDelayRequest < 60_000;
    long lagTolerance = user.trustFactorSetting("timer.lt");
    FeedbackRequest<?> oldest = connection.feedbackQueue().peek();
    long transactionAge = oldest == null ? 0 : oldest.passedTime();
    boolean transactionTimeout = transactionAge * (lowToleranceMode ? 1.25 : 1) > lagTolerance + playerPing + averagePing / 2.0;
    long positionTimeoutTolerance = meta.protocol().emptyFlyingPacketsAreExplicitlySent() ? 0 : 1100;
    boolean activeExclude = meta.movement().isInVehicle() || meta.abilities().inGameModeIncludePending(GameMode.SPECTATOR);
    boolean positionTimeout = !activeExclude && now - connection.lastMovementPacket() > playerPing + averagePing / 2 + lagTolerance + positionTimeoutTolerance;
    boolean requestBuffer = transactionTimeout || positionTimeout;
    if (!requestBuffer && connection.lastBlinkState) {
      connection.blinkDeactivated = now;
    }
    connection.lastBlinkState = requestBuffer;

    int blinkCount = buffer.isBlinking() ? buffer.size() : 0;
    long afterBlink = blinkCount > 500 ? 750 : 250;
    if (reverseBlink && !user.isDeadOnServer() && blinkCount <= 8000 && now - connection.lastRespawn > 3000
      && (requestBuffer || now - connection.blinkDeactivated < afterBlink)) {
      if (!buffer.isBlinking()) {
        connection.firstEnqueue = now;
      }
      buffer.holdForBlink(event, user.binding().protocolVersion());
      cancellation.setCancelled(true);
      connection.lastBufferEnqueue = now;
      connection.delayedPackets = 0;
      return;
    }

    long nowNanos = System.nanoTime();
    buffer.releaseBefore(event, nowNanos);
    if (blinkCount > 0) {
      connection.lastBufferEnqueue = now;
      connection.timestampRequiredForAttack = now + 250;
      if (buffer.isBlinking()) {
        buffer.holdForBlink(event, user.binding().protocolVersion());
        cancellation.setCancelled(true);
      }
      if (connection.lastBufferNotification + 30_000 < now) {
        connection.lastBufferNotification = now;
        String message = player.getName() + " got " + blinkCount + " packets buffered (" + (now - connection.firstEnqueue) + "ms).";
        String shortMessage = player.getName() + " " + blinkCount + " packets halted";
        MessageSeverity severity = blinkCount > 1000 ? MessageSeverity.MEDIUM : MessageSeverity.LOW;
        DebugBroadcast.broadcast(player, MessageCategory.PKBF, severity, message, shortMessage);
      }
      if (buffer.isBlinking()) {
        return;
      }
    }

    if (reverseLag && (significantPingGain || delayRequested)) {
      long requestedDelay = Math.max(delayRequested ? 100 : 0, Math.max(playerLatencyGain, 100) / 2);
      long delay = Math.min(connection.delayedPackets++ / 2, requestedDelay);
      buffer.delayUntil(event, user.binding().protocolVersion(), nowNanos + delay * 1_000_000);
      cancellation.setCancelled(true);
      if (connection.lastDelayNotification + 30_000 < now) {
        connection.lastDelayNotification = now;
        String message = player.getName() + " is being delayed by " + requestedDelay + "ms.";
        String shortMessage = player.getName() + " " + requestedDelay + "ms delayed";
        MessageSeverity severity = requestedDelay > 50 ? MessageSeverity.MEDIUM : MessageSeverity.LOW;
        DebugBroadcast.broadcast(player, MessageCategory.PKDL, severity, message, shortMessage);
      }
    } else {
      connection.delayedPackets = 0;
      if (buffer.size() > 0) {
        buffer.delayUntil(event, user.binding().protocolVersion(), nowNanos);
        cancellation.setCancelled(true);
      }
    }
  }
}

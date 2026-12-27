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

package de.jpx3.intave.module.debug;

import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.immutable.ClientTickEndPacket;
import de.jpx3.intave.packet.contract.immutable.EntityInteraction;
import de.jpx3.intave.packet.contract.mutable.MutableEntityDestroyPacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.share.PlayerProfile;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;

import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_DESTROY;
import static de.jpx3.intave.user.MessageChannel.DEBUG_COLLISIONS;

/** Owns overlay lifetimes and a shared display ID space on one connection's event loop. */
final class ViewerDisplays {
  private final Map<MessageChannel, DebugOverlay.Ticking> ticking = new EnumMap<>(MessageChannel.class);
  private final Map<MessageChannel, WireframeOverlay> wireframes = new EnumMap<>(MessageChannel.class);
  private int nextEntityId = Integer.MIN_VALUE;
  private final Map<StationaryBot.Kind, StationaryBot> bots = new EnumMap<>(StationaryBot.Kind.class);
  private ReplayAnimation replay;
  private BlockCheck blockCheck;
  private ScheduledFuture<?> blockCheckTimer;

  void playReplay(User user, PlayerProfile profile) {
    if (replay != null) return;
    replay = new ReplayAnimation(user, profile, allocateIds(ReplayAnimation.ENTITY_COUNT), ids -> {
      replay = null;
      destroy(user, ids);
    });
    replay.advance();
  }

  void tickDiagnostics(User user) {
    for (StationaryBot bot : bots.values()) {
      bot.lookAtViewer(user);
    }
    if (blockCheck != null && blockCheckTimer == null) {
      tickBlockCheck(user);
    }
  }

  private void tickBlockCheck(User user) {
    if (!blockCheck.tick(user, this::allocateIds, ids -> destroy(user, ids))) {
      stopBlockCheck(user);
    }
  }

  boolean toggleBlockCheck(User user, Integer startId, int interval) {
    if (blockCheck != null) {
      stopBlockCheck(user);
      if (startId == null) {
        return false;
      }
    }
    blockCheck = new BlockCheck(user, startId == null ? 0 : startId, interval);
    tickBlockCheck(user);
    // Older clients can send only one movement packet per second while standing still.
    if (blockCheck != null && user.protocolVersion() < ClientTickEndPacket.FIRST_PROTOCOL) {
      blockCheckTimer = user.binding().eventLoop().scheduleWithFixedDelay(() -> {
        if (!user.binding().isActivePlayConnection()) {
          discardBlockCheck();
          return;
        }
        tickBlockCheck(user);
      }, 50, 50, TimeUnit.MILLISECONDS);
    }
    return true;
  }

  private void stopBlockCheck(User user) {
    if (blockCheck != null) {
      blockCheck.clear(user);
      destroy(user, blockCheck.entityIds().toArray());
      discardBlockCheck();
    }
  }

  private void discardBlockCheck() {
    if (blockCheckTimer != null) {
      blockCheckTimer.cancel(false);
      blockCheckTimer = null;
    }
    blockCheck = null;
  }

  void interact(User user, Cancellable cancellation, EntityInteraction packet) {
    for (StationaryBot bot : bots.values()) bot.interact(user, cancellation, packet);
  }

  void leavePlay() {
    // The client has already changed protocol state. Don't send play packets here.
    discardBlockCheck();
    ticking.values().forEach(DebugOverlay.Ticking::close);
    for (StationaryBot bot : bots.values()) bot.stop();
    bots.clear();
    if (replay != null) replay.stop(false);
  }

  boolean toggleBot(User user, StationaryBot.Kind kind) {
    StationaryBot existing = bots.remove(kind);
    if (existing != null) {
      existing.despawn(user);
      return false;
    }
    StationaryBot bot = kind.factory.apply(allocateIds(1), user.meta().movement());
    bots.put(kind, bot);
    bot.spawn(user, kind.name);
    return true;
  }

  boolean isTicking(MessageChannel channel) {
    DebugOverlay.Ticking overlay = ticking.get(channel);
    return overlay != null && overlay.active();
  }

  void recordHitRay(RawVector3d from, RawVector3d to) {
    HitRayOverlay ray = (HitRayOverlay) overlay(DebugOverlay.Kind.HITRAY);
    ray.record(from, to);
  }

  void recordHitboxChange(User user, Entity entity, Entity.HitboxChange change) {
    ((HitboxChangeOverlay) overlay(DebugOverlay.Kind.HITBOX_CHANGES)).record(user, entity, change);
  }

  void recordBlockCacheEvent(BlockPosition pos, String event) {
    ((BlockCacheOverlay) overlay(DebugOverlay.Kind.BLOCK_CACHE)).record(pos, event);
  }

  void subscribe(User user, DebugOverlay.Kind kind) {
    overlay(kind).subscribe(user);
  }

  void recordReach(double blocks) {
    ((ReachHistogramOverlay) overlay(DebugOverlay.Kind.REACH)).record(blocks);
  }

  void recordPlayerAction(String message) {
    ((ActionsOverlay) overlay(DebugOverlay.Kind.ACTIONS)).record(message);
  }

  void sortPacketTraffic(PacketTrafficSort sort) {
    ((PacketTrafficOverlay) overlay(DebugOverlay.Kind.PACKETS)).setSort(sort);
  }

  private DebugOverlay.Ticking overlay(DebugOverlay.Kind kind) {
    return ticking.computeIfAbsent(kind.channel, unused -> kind.factory.get());
  }

  void tick(User user, DebugOverlay.Kind kind) {
    DebugOverlay.Ticking overlay = overlay(kind);
    overlay.subscribe(user);
    overlay.update(user, this::allocateIds, ids -> destroy(user, ids));
  }

  void updateBoxes(User user, MessageChannel channel, int stateId, Map<?, BoundingBox> boxes) {
    wireframes.computeIfAbsent(channel, key -> new WireframeOverlay(key == DEBUG_COLLISIONS))
      .update(user, stateId, boxes, this::allocateIds, ids -> destroy(user, ids));
  }

  boolean isEmpty() {
    return bots.isEmpty() && replay == null && blockCheck == null && ticking.isEmpty() && wireframes.isEmpty();
  }

  void clear(User user, MessageChannel channel) {
    DebugOverlay.Ticking active = ticking.remove(channel);
    if (active != null) active.close();
    DebugOverlay overlay = active != null ? active : wireframes.remove(channel);
    if (overlay != null) destroy(user, overlay.entityIds().toArray());
  }

  void clear(User user) {
    stopBlockCheck(user);
    if (replay != null) replay.stop(true);
    for (StationaryBot bot : bots.values()) bot.despawn(user);
    bots.clear();
    destroy(user, Stream.concat(ticking.values().stream(), wireframes.values().stream())
      .flatMapToInt(DebugOverlay::entityIds).toArray());
    ticking.values().forEach(DebugOverlay.Ticking::close);
    ticking.clear();
    wireframes.clear();
  }

  private int allocateIds(int count) {
    int first = nextEntityId;
    nextEntityId += count;
    return first;
  }

  private void destroy(User user, int[] ids) {
    if (ids.length == 0) return;
    MutableEntityDestroyPacket packet = WirePackets.createPlayPacket(ENTITY_DESTROY, user.protocolVersion());
    packet.setEntityIds(ids);
    PacketSender.sendSilently(user, packet);
  }
}

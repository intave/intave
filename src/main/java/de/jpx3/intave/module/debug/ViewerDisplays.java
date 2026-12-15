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
import de.jpx3.intave.packet.contract.immutable.EntityInteraction;
import de.jpx3.intave.packet.contract.mutable.MutableEntityDestroyPacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.RawVector3d;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import org.bukkit.event.Cancellable;

import java.util.EnumMap;
import java.util.Map;
import java.util.stream.Stream;

import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_DESTROY;
import static de.jpx3.intave.user.MessageChannel.DEBUG_COLLISIONS;

/** Owns overlay lifetimes and a shared display ID space on one connection's event loop. */
final class ViewerDisplays {
  private final Map<MessageChannel, DebugOverlay.Ticking> ticking = new EnumMap<>(MessageChannel.class);
  private final Map<MessageChannel, WireframeOverlay> wireframes = new EnumMap<>(MessageChannel.class);
  private int nextEntityId = Integer.MIN_VALUE;
  private ShieldBot shieldBot;

  void updateShieldBot(User user) {
    if (shieldBot != null) shieldBot.lookAtViewer(user);
  }

  void interact(User user, Cancellable cancellation, EntityInteraction packet) {
    if (shieldBot != null) shieldBot.interact(user, cancellation, packet);
  }

  void leavePlay() {
    // The client has already changed protocol state. Don't send play packets here.
    if (shieldBot != null) shieldBot.cancelCooldown();
  }

  boolean toggleShieldBot(User user) {
    if (shieldBot != null) {
      removeShieldBot(user);
      return false;
    }
    shieldBot = new ShieldBot(allocateIds(1), user.meta().movement());
    shieldBot.spawn(user);
    return true;
  }

  private void removeShieldBot(User user) {
    if (shieldBot == null) return;
    shieldBot.despawn(user);
    shieldBot = null;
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

  void recordFeedbackLatency(long millis) {
    ((PingOverlay) overlay(DebugOverlay.Kind.PING)).record(millis);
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
    overlay(kind).update(user, this::allocateIds, ids -> destroy(user, ids));
  }

  void updateBoxes(User user, MessageChannel channel, int stateId, Map<?, BoundingBox> boxes) {
    wireframes.computeIfAbsent(channel, key -> new WireframeOverlay(key == DEBUG_COLLISIONS))
      .update(user, stateId, boxes, this::allocateIds, ids -> destroy(user, ids));
  }

  boolean isEmpty() {
    return shieldBot == null && ticking.isEmpty() && wireframes.isEmpty();
  }

  void clear(User user, MessageChannel channel) {
    DebugOverlay overlay = ticking.remove(channel);
    if (overlay == null) overlay = wireframes.remove(channel);
    if (overlay != null) destroy(user, overlay.entityIds().toArray());
  }

  void clear(User user) {
    removeShieldBot(user);
    destroy(user, Stream.concat(ticking.values().stream(), wireframes.values().stream())
      .flatMapToInt(DebugOverlay::entityIds).toArray());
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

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

import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.immutable.EntityInteraction;
import de.jpx3.intave.packet.contract.mutable.MutableEntityDestroyPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerInfoPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerListRemoval;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.entity.EntityLookWirePacket;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.packet.wire.payload.EntityHeadRotationWirePacket;
import de.jpx3.intave.share.EntityUseAction;
import de.jpx3.intave.share.PlayerProfile;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;
import org.bukkit.event.Cancellable;

import java.util.Collections;
import java.util.UUID;
import java.util.function.BiFunction;

import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_8;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_19_3;

/** Private practice player tracked like a normal entity on the viewer's connection. */
abstract class StationaryBot {
  enum Kind {
    SHIELD("ShieldBot", "shield", ShieldBot::new),
    ATTACK("AttackBot", "attackbot", AttackBot::new);

    final String name, messageKey;
    final BiFunction<Integer, MovementMetadata, StationaryBot> factory;

    Kind(String name, String messageKey, BiFunction<Integer, MovementMetadata, StationaryBot> factory) {
      this.name = name;
      this.messageKey = messageKey;
      this.factory = factory;
    }
  }

  private static final double SPAWN_DISTANCE = 2.5;
  static final float STANDING_EYE_HEIGHT = 1.62f;
  final int entityId;
  private final UUID profileId = UUID.randomUUID();
  final Position position;
  private byte yaw, pitch;

  StationaryBot(int entityId, MovementMetadata viewer) {
    this.entityId = entityId;
    position = viewer.position().add(-viewer.yawSine() * SPAWN_DISTANCE, 0, viewer.yawCosine() * SPAWN_DISTANCE);
    updateRotation(viewer);
  }

  final void spawn(User user, String name) {
    int protocol = user.protocolVersion();
    // 1.7 carries the profile in the spawn itself.
    if (protocol >= VER_1_8) {
      MutablePlayerInfoPacket info = WirePackets.createPlayPacket(PLAYER_INFO, protocol);
      info.setAddPlayerActions();
      info.appendPlayer(new PlayerProfile(profileId, name, Collections.emptyList()), 0, 0, false, null);
      PacketSender.send(user, info);
    }
    EntitySpawnWirePacket.player(protocol, entityId, profileId, name, position, yaw, pitch)
      .forEach(packet -> PacketSender.send(user, packet));
    onSpawn(user);
    if (protocol >= VER_1_8 && protocol < VER_1_19_3) removeProfile(user);
  }

  final void lookAtViewer(User user) {
    byte previousYaw = yaw, previousPitch = pitch;
    updateRotation(user.meta().movement());
    if (yaw == previousYaw && pitch == previousPitch) return;
    PacketSender.send(user, EntityLookWirePacket.of(user.protocolVersion(), entityId, yaw, pitch, true));
    if (yaw != previousYaw) PacketSender.send(user, EntityHeadRotationWirePacket.of(user.protocolVersion(), entityId, yaw));
  }

  private void updateRotation(MovementMetadata viewer) {
    Position target = viewer.interactionPosition();
    double dx = target.getX() - position.getX();
    double dy = target.getY() - position.getY() + viewer.eyeHeight() - STANDING_EYE_HEIGHT;
    double dz = target.getZ() - position.getZ();
    double horizontal = Math.sqrt(dx * dx + dz * dz);
    // Keep the last heading when the viewer is directly overhead or below.
    if (horizontal > 1e-6) yaw = EntityLookWirePacket.packRadians(Math.atan2(-dx, dz));
    if (horizontal > 1e-6 || dy != 0) pitch = EntityLookWirePacket.packRadians(Math.atan2(-dy, horizontal));
  }

  final void interact(User user, Cancellable cancellation, EntityInteraction packet) {
    if (packet.entityId() != entityId) return;
    cancellation.setCancelled(true);
    if (packet.action() == EntityUseAction.ATTACK) onAttack(user);
  }

  abstract void onSpawn(User user);

  void onAttack(User user) {}

  void onDespawn(User user) {}

  abstract void stop();

  final void despawn(User user) {
    onDespawn(user);
    stop();
    MutableEntityDestroyPacket destroy = WirePackets.createPlayPacket(ENTITY_DESTROY, user.protocolVersion());
    destroy.setEntityIds(new int[]{entityId});
    PacketSender.send(user, destroy);
    if (user.protocolVersion() >= VER_1_19_3) removeProfile(user);
  }

  private void removeProfile(User user) {
    PacketSender.send(user, MutablePlayerListRemoval.create(user.protocolVersion(), Collections.singletonList(profileId)));
  }
}

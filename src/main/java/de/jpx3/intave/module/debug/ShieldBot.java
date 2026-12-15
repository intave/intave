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

import de.jpx3.intave.item.EquipmentSlot;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.immutable.EntityEquipmentPacket.Slot;
import de.jpx3.intave.packet.contract.immutable.EntityInteraction;
import de.jpx3.intave.packet.contract.mutable.MutableEntityDestroyPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityMetadataPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerInfoPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerListRemoval;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.entity.EntityLookWirePacket;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.packet.wire.payload.EntityEquipmentWirePacket;
import de.jpx3.intave.packet.wire.payload.EntityHeadRotationWirePacket;
import de.jpx3.intave.player.inventory.PlayerInventory;
import de.jpx3.intave.share.EntityUseAction;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.share.PlayerProfile;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;
import org.bukkit.event.Cancellable;

import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import static de.jpx3.intave.packet.contract.PacketType.Server.*;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_19_3;

/** A client-only player sent through the normal entity and shield trackers. */
final class ShieldBot {
  private static final MinecraftKey SHIELD = MinecraftKey.withDefaultNamespace("shield");
  private static final byte USING_OFF_HAND = 0x03;
  private static final double SPAWN_DISTANCE = 2.5;
  private static final float STANDING_EYE_HEIGHT = 1.62f;
  private final int entityId;
  private final UUID profileId = UUID.randomUUID();
  private final Position position;
  private byte yaw, pitch;
  private ScheduledFuture<?> cooldown;

  ShieldBot(int entityId, MovementMetadata viewer) {
    this.entityId = entityId;
    position = viewer.position().add(-viewer.yawSine() * SPAWN_DISTANCE, 0, viewer.yawCosine() * SPAWN_DISTANCE);
    updateRotation(viewer);
  }

  void spawn(User user) {
    int protocol = user.protocolVersion();
    MutablePlayerInfoPacket info = WirePackets.createPlayPacket(PLAYER_INFO, protocol);
    info.setAddPlayerActions();
    info.appendPlayer(new PlayerProfile(profileId, "ShieldBot", Collections.emptyList()), 0, 0, false, null);
    PacketSender.send(user, info);
    EntitySpawnWirePacket.player(protocol, entityId, profileId, position, yaw, pitch)
      .forEach(packet -> PacketSender.send(user, packet));
    // The client looks up the active item when the living flags change.
    PacketSender.send(user, EntityEquipmentWirePacket.singleSlot(protocol, entityId, Slot.OFF_HAND, new ItemStack(SHIELD, 1, protocol)));
    setBlocking(user, true);
    // Older clients cannot keep an unlisted profile in the player list.
    if (protocol < VER_1_19_3) removeProfile(user);
  }

  void lookAtViewer(User user) {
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

  void interact(User user, Cancellable cancellation, EntityInteraction packet) {
    if (packet.entityId() != entityId) return;
    cancellation.setCancelled(true);
    if (packet.action() != EntityUseAction.ATTACK || cooldown != null || !holdingAxe(user)) return;

    setBlocking(user, false);
    cooldown = user.binding().eventLoop().schedule(() -> {
      cooldown = null;
      if (user.binding().isActivePlayConnection()) setBlocking(user, true);
    }, 5, TimeUnit.SECONDS);
  }

  private boolean holdingAxe(User user) {
    PlayerInventory inventory = user.meta().inventory().playerInventory();
    if (!inventory.isKnown(EquipmentSlot.MAIN_HAND)) {
      // Creative slot edits can leave the tracked item unknown.
      return user.meta().inventory().heldItemType().name().endsWith("_AXE");
    }
    ItemStack item = inventory.equipped(EquipmentSlot.MAIN_HAND);
    return item != null && item.type().path().endsWith("_axe");
  }

  private void setBlocking(User user, boolean blocking) {
    MutableEntityMetadataPacket metadata = WirePackets.createPlayPacket(ENTITY_METADATA, user.protocolVersion());
    metadata.setEntityId(entityId);
    metadata.setLivingFlags(blocking ? USING_OFF_HAND : 0);
    PacketSender.send(user, metadata);
  }

  void cancelCooldown() {
    if (cooldown != null) cooldown.cancel(false);
  }

  void despawn(User user) {
    cancelCooldown();
    MutableEntityDestroyPacket destroy = WirePackets.createPlayPacket(ENTITY_DESTROY, user.protocolVersion());
    destroy.setEntityIds(new int[]{entityId});
    PacketSender.send(user, destroy);
    if (user.protocolVersion() >= VER_1_19_3) removeProfile(user);
  }

  private void removeProfile(User user) {
    PacketSender.send(user, MutablePlayerListRemoval.create(user.protocolVersion(), Collections.singletonList(profileId)));
  }
}

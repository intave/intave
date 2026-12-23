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
import de.jpx3.intave.packet.contract.mutable.MutableEntityMetadataPacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.payload.EntityEquipmentWirePacket;
import de.jpx3.intave.player.inventory.PlayerInventory;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;

import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_METADATA;

final class ShieldBot extends StationaryBot {
  private static final MinecraftKey SHIELD = MinecraftKey.withDefaultNamespace("shield");
  private static final byte USING_OFF_HAND = 0x03;
  private ScheduledFuture<?> cooldown;

  ShieldBot(int entityId, MovementMetadata viewer) {
    super(entityId, viewer);
  }

  @Override
  void onSpawn(User user) {
    int protocol = user.protocolVersion();
    // The client looks up the active item when the living flags change.
    PacketSender.send(user, EntityEquipmentWirePacket.singleSlot(protocol, entityId, Slot.OFF_HAND, new ItemStack(SHIELD, 1, protocol)));
    setBlocking(user, true);
  }

  @Override
  void onAttack(User user) {
    if (cooldown != null || !holdingAxe(user)) return;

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

  @Override
  void stop() {
    if (cooldown != null) cooldown.cancel(false);
  }
}

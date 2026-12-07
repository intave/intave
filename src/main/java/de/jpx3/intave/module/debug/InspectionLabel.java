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
import de.jpx3.intave.packet.contract.mutable.MutableEntityPositionPacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.entity.EntityMetadataWirePacket;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.share.ChatComponent;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;

import java.util.UUID;

import static de.jpx3.intave.packet.contract.PacketType.Server.ENTITY_TELEPORT;

final class InspectionLabel {
  final int entityId;
  private Position position;
  private String text;

  InspectionLabel(int entityId) {
    this.entityId = entityId;
  }

  void update(User user, Position nextPosition, ChatComponent component) {
    String nextText = component.json();
    int protocol = user.protocolVersion();
    if (position == null) {
      PacketSender.sendSilently(user, EntitySpawnWirePacket.textDisplay(protocol, entityId, UUID.randomUUID(), nextPosition));
      PacketSender.sendSilently(user, EntityMetadataWirePacket.textDisplay(protocol, entityId, component));
    } else {
      if (!position.equals(nextPosition)) {
        MutableEntityPositionPacket move = WirePackets.createPlayPacket(ENTITY_TELEPORT, protocol);
        move.setEntityId(entityId);
        move.setPosition(nextPosition);
        PacketSender.sendSilently(user, move);
      }
      if (!text.equals(nextText)) {
        PacketSender.sendSilently(user, EntityMetadataWirePacket.textDisplayContent(protocol, entityId, component));
      }
    }
    position = nextPosition;
    text = nextText;
  }
}

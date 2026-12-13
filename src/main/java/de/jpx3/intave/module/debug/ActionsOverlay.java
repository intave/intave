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
import de.jpx3.intave.packet.wire.entity.EntityMetadataWirePacket;
import de.jpx3.intave.packet.wire.entity.EntityPositionWirePacket;
import de.jpx3.intave.packet.wire.entity.EntitySpawnWirePacket;
import de.jpx3.intave.share.ChatComponent;
import de.jpx3.intave.share.PlayerAction;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;

import java.util.ArrayDeque;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

import static de.jpx3.intave.check.movement.environment.MoveMetric.SNEAKING;
import static de.jpx3.intave.check.movement.environment.MoveMetric.SPRINTING;

final class ActionsOverlay implements DebugOverlay.Ticking {
  private static final int HISTORY_LIMIT = 6;
  private final ArrayDeque<String> history = new ArrayDeque<>(HISTORY_LIMIT);
  private boolean dirty, sprinting, sneaking;
  private Position anchor;
  private int entityId;

  static String describe(User user, PlayerAction action) {
    MovementMetadata movement = user.meta().movement();
    switch (action) {
      case START_SPRINTING:
        if (user.meta().inventory().inventoryOpen()) return "Start sprint  Ignored while inventory is open";
        return "Start sprint  Attack timer " + ticks(user.meta().attack().attackPastTicks);
      case STOP_SPRINTING:
        return "Stop sprint  Duration " + ticks(movement.ticks(SPRINTING))
          + "  Attack timer " + ticks(user.meta().attack().attackPastTicks);
      case PRESS_SHIFT_KEY:
      case START_SNEAKING:
        return movement.isSneaking() ? "Press sneak" : "Press sneak  Dismount";
      case RELEASE_SHIFT_KEY:
      case STOP_SNEAKING:
        return "Release sneak  Duration " + ticks(movement.ticks(SNEAKING));
      case STOP_SLEEPING: return "Leave bed";
      case RIDING_JUMP:
      case START_RIDING_JUMP: return "Start mount jump";
      case STOP_RIDING_JUMP: return "Stop mount jump";
      case OPEN_INVENTORY: return "Open mount inventory";
      case START_FALL_FLYING: return "Request gliding";
      default: return action.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }
  }

  private static String ticks(int value) {
    return value + (value == 1 ? " tick" : " ticks");
  }

  void record(String message) {
    if (history.size() == HISTORY_LIMIT) history.removeLast();
    history.addFirst(message);
    dirty = true;
  }

  @Override
  public IntStream entityIds() {
    return anchor == null ? IntStream.empty() : IntStream.of(entityId);
  }

  @Override
  public void update(User user, IntUnaryOperator allocate, Consumer<int[]> destroy) {
    MovementMetadata movement = user.meta().movement();
    int protocol = user.protocolVersion();
    Position eyes = movement.position().add(0, movement.eyeHeight(), 0);
    boolean first = anchor == null;
    if (!first && !anchor.equals(eyes)) {
      PacketSender.sendSilently(user, EntityPositionWirePacket.teleport(protocol, entityId, eyes));
    }
    anchor = eyes;
    if (!first && !dirty && sprinting == movement.isSprinting() && sneaking == movement.isSneaking()) return;

    sprinting = movement.isSprinting();
    sneaking = movement.isSneaking();
    ChatComponent content = content(protocol);
    if (first) {
      entityId = allocate.applyAsInt(1);
      PacketSender.sendSilently(user, EntitySpawnWirePacket.textDisplay(protocol, entityId, UUID.randomUUID(), eyes));
      PacketSender.sendSilently(user, EntityMetadataWirePacket.billboardPanel(protocol, entityId, content,
        0f, -1f, -PANEL_DEPTH, 0.25f, true));
    } else {
      PacketSender.sendSilently(user, EntityMetadataWirePacket.textDisplayContent(protocol, entityId, content));
    }
    dirty = false;
  }

  private ChatComponent content(int protocol) {
    InspectionText text = new InspectionText(protocol);
    text.line(null, "Player actions", "white");
    text.line(null, "Sprint ", "gray");
    text.append(sprinting ? "on" : "off", sprinting ? "green" : "white");
    text.append("    Sneak ", "gray");
    text.append(sneaking ? "on" : "off", sneaking ? "green" : "white");
    if (history.isEmpty()) text.line(null, "Waiting for an action", "gray");
    boolean latest = true;
    for (String action : history) {
      text.line(null, action, latest ? "aqua" : "gray");
      latest = false;
    }
    return text.component();
  }
}

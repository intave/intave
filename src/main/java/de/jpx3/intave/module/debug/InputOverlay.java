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
import de.jpx3.intave.share.Input;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;

import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.function.Predicate;
import java.util.stream.IntStream;

import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_21_2;

final class InputOverlay implements DebugOverlay.Ticking {
  private static final float KEY_SCALE = 0.55f;
  private static final float FONT_PIXEL = 0.025f * KEY_SCALE;

  private enum Key {
    FORWARD("W", 0, 0, Input::forwardKey),
    LEFT("A", -17, 1, Input::leftKey),
    BACKWARD("S", 0, 1, Input::backwardKey),
    RIGHT("D", 17, 1, Input::rightKey),
    SNEAK("Sneak", -38, 2, Input::sneakKey),
    JUMP("Jump", 0, 2, Input::jumpKey),
    SPRINT("Sprint", 38, 2, Input::sprintKey);

    final ChatComponent label;
    final float x, y;
    final Predicate<Input> pressed;

    Key(String label, int offsetPixels, int row, Predicate<Input> pressed) {
      this.label = ChatComponent.legacy(" " + label + " ");
      this.x = 0.85f + offsetPixels * FONT_PIXEL;
      this.y = -0.6375f - row * 14 * FONT_PIXEL;
      this.pressed = pressed;
    }
  }

  private static final Key[] KEYS = Key.values();
  private static final int RELEASED_COLOR = 0xE019222C, PRESSED_COLOR = 0xFF167456;
  private Position anchor;
  private Input previous;
  private int firstId;

  @Override
  public IntStream entityIds() {
    return anchor == null ? IntStream.empty() : IntStream.range(firstId, firstId + KEYS.length);
  }

  @Override
  public void update(User user, IntUnaryOperator allocate, Consumer<int[]> destroy) {
    int protocol = user.protocolVersion();
    if (protocol < VER_1_21_2) return;
    MovementMetadata movement = user.meta().movement();
    Position eyes = movement.position().add(0, movement.eyeHeight(), 0);
    Input input = movement.input;
    boolean spawn = anchor == null;
    if (spawn) {
      firstId = allocate.applyAsInt(KEYS.length);
    } else if (!eyes.equals(anchor)) {
      entityIds().forEach(id -> PacketSender.sendSilently(user, EntityPositionWirePacket.teleport(protocol, id, eyes)));
    }
    anchor = eyes;
    if (input.equals(previous)) return;
    for (Key key : KEYS) {
      int id = firstId + key.ordinal();
      boolean pressed = key.pressed.test(input);
      int color = pressed ? PRESSED_COLOR : RELEASED_COLOR;
      if (spawn) {
        PacketSender.sendSilently(user, EntitySpawnWirePacket.textDisplay(protocol, id, UUID.randomUUID(), eyes));
        PacketSender.sendSilently(user, EntityMetadataWirePacket.billboardPanel(protocol, id, key.label,
          key.x, key.y, -PANEL_DEPTH, KEY_SCALE, false, color));
      } else if (pressed != key.pressed.test(previous)) {
        PacketSender.sendSilently(user, EntityMetadataWirePacket.textDisplayBackgroundColor(protocol, id, color));
      }
    }
    previous = input;
  }
}

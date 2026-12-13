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

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import de.jpx3.intave.share.ChatComponent;

import static de.jpx3.intave.user.meta.ProtocolMetadata.*;

/** Builds a styled display label or plain chat for the viewer's protocol. */
class InspectionText {
  final int protocol;
  private final JsonArray parts = new JsonArray();
  private final StringBuilder chat = new StringBuilder();

  InspectionText(int protocol) {
    this.protocol = protocol;
  }

  void line(String sprite, String text, String color) {
    if (protocol < VER_1_19_4) {
      if (chat.length() > 0) chat.append('\n');
      chat.append(text);
      return;
    }
    boolean title = parts.size() == 0;
    if (!title) parts.add(new JsonPrimitive("\n"));
    if (sprite != null && protocol >= VER_1_21_9) {
      JsonObject icon = new JsonObject();
      icon.addProperty("sprite", "minecraft:" + sprite);
      // Items shared the blocks atlas until 1.21.11.
      if (sprite.startsWith("item/") && protocol >= VER_1_21_11) icon.addProperty("atlas", "minecraft:items");
      parts.add(icon);
      text = " " + text;
    }
    addSpan(text, color, title);
  }

  void append(String text, String color) {
    if (protocol < VER_1_19_4) chat.append(text);
    else addSpan(text, color, false);
  }

  void reading(String label, String value) {
    line(null, label + " ", "gray");
    append(value, "white");
  }

  private void addSpan(String text, String color, boolean bold) {
    JsonObject span = new JsonObject();
    span.addProperty("text", text);
    span.addProperty("color", color);
    if (bold) span.addProperty("bold", true);
    parts.add(span);
  }

  ChatComponent component() {
    JsonObject root = new JsonObject();
    root.addProperty("text", "");
    root.add("extra", parts);
    return ChatComponent.json(root.toString());
  }

  String chat() {
    return chat.toString();
  }
}

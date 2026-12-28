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

package de.jpx3.intave.module.tracker.player;

import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.EntityVelocityPacket;
import de.jpx3.intave.packet.contract.immutable.PrimaryEntityAddressed;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.user.User;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;

final class PacketLogFormatter {
  private static final int MAX_ELEMENTS = 40;
  private static final int MAX_CHARS = 4096;

  // Inspect decoded data directly. Some packet accessors mark their contents as mutated.
  private static final ClassValue<List<Field>> FIELDS = new ClassValue<List<Field>>() {
    @Override
    protected List<Field> computeValue(Class<?> type) {
      List<Field> fields = new ArrayList<>();
      for (Class<?> c = type; c != Object.class && c != AbstractMutable.class; c = c.getSuperclass()) {
        for (Field field : c.getDeclaredFields()) {
          if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) continue;
          field.setAccessible(true);
          fields.add(field);
        }
      }
      return fields;
    }
  };

  static String describe(Packet packet, User user) {
    StringJoiner fields = new StringJoiner(", ", "{", "}");
    try {
      for (Field field : FIELDS.get(packet.getClass())) {
        if (fields.length() >= MAX_CHARS) {
          fields.add("...");
          break;
        }
        fields.add(field.getName() + "=" + value(field.get(packet), 0));
      }
      if (packet instanceof PrimaryEntityAddressed) {
        int id = ((PrimaryEntityAddressed) packet).entityId();
        fields.add("entity=" + (packet.type() instanceof PacketType.Server
          ? user.meta().connection().serverEntityById(id) : user.meta().connection().clientEntityById(id)));
      }
      if (packet instanceof EntityVelocityPacket) {
        Motion motion = ((EntityVelocityPacket) packet).motionSnapshot();
        fields.add("x=" + motion.motionX + ", y=" + motion.motionY + ", z=" + motion.motionZ);
      }
    } catch (IllegalAccessException | RuntimeException failure) {
      fields.add("<unavailable>");
    }
    return fields.toString();
  }

  private static String value(Object object, int depth) {
    if (object == null) return "null";
    if (depth > 3) return "...";
    if (object.getClass().isArray()) {
      int length = Array.getLength(object);
      StringJoiner result = new StringJoiner(", ", "[", "]");
      int i = 0;
      while (i < length && i < MAX_ELEMENTS && result.length() < MAX_CHARS) {
        result.add(value(Array.get(object, i++), depth + 1));
      }
      if (i < length) result.add("...");
      return result.toString();
    }
    if (object instanceof Collection || object instanceof Map) {
      boolean map = object instanceof Map;
      Collection<?> elements = map ? ((Map<?, ?>) object).entrySet() : (Collection<?>) object;
      StringJoiner result = new StringJoiner(", ", map ? "{" : "[", map ? "}" : "]");
      int count = 0;
      for (Object element : elements) {
        if (count++ == MAX_ELEMENTS || result.length() >= MAX_CHARS) {
          result.add("...");
          break;
        }
        result.add(value(element, depth + 1));
      }
      return result.toString();
    }
    if (object instanceof Map.Entry) {
      Map.Entry<?, ?> entry = (Map.Entry<?, ?>) object;
      return value(entry.getKey(), depth) + "=" + value(entry.getValue(), depth);
    }
    String text = object.toString();
    if (text.length() > MAX_CHARS) text = text.substring(0, MAX_CHARS) + "...";
    text = text.replace("\r", "\\r").replace("\n", "\\n");
    return object instanceof String ? "\"" + text + "\"" : text;
  }

  private PacketLogFormatter() {
  }
}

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

package de.jpx3.intave.player.attribute;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import static de.jpx3.intave.version.ProtocolVersions.*;

public enum AttributeType {
  MOVEMENT_SPEED(VER_1_7_10, 0.1F, "generic.movement_speed", "generic.movementSpeed"),
  MAX_HEALTH(VER_1_7_10, 20.0, "generic.max_health", "generic.maxHealth"),
  KNOCKBACK_RESISTANCE(VER_1_7_10, 0.0, "generic.knockback_resistance", "generic.knockbackResistance"),
  ATTACK_DAMAGE(VER_1_7_10, 1.0, "generic.attack_damage", "generic.attackDamage"),
  ATTACK_KNOCKBACK(VER_1_21, 0.0, "generic.attack_knockback"),
  ATTACK_SPEED(VER_1_9, 4.0, "generic.attack_speed", "generic.attackSpeed"),
  ARMOR(VER_1_9, 0.0, "generic.armor"),
  ARMOR_TOUGHNESS(VER_1_9_1, 0.0, "generic.armor_toughness", "generic.armorToughness"),
  BLOCK_INTERACTION_RANGE(VER_1_20_5, 4.5, "player.block_interaction_range"),
  BLOCK_BREAK_SPEED(VER_1_20_5, 1.0, "player.block_break_speed"),
  MINING_EFFICIENCY(VER_1_21, 0.0, "player.mining_efficiency"),
  SUBMERGED_MINING_SPEED(VER_1_21, 0.2, "player.submerged_mining_speed"),
  ENTITY_INTERACTION_RANGE(VER_1_20_5, 3.0, "player.entity_interaction_range"),
  GRAVITY(VER_1_20_5, 0.08, "generic.gravity"),
  JUMP_STRENGTH(VER_1_20_5, 0.42F, "generic.jump_strength"),
  STEP_HEIGHT(VER_1_20_5, 0.6, "generic.step_height"),
  SCALE(VER_1_20_5, 1.0, "generic.scale"),
  SNEAKING_SPEED(VER_1_21, 0.3, "player.sneaking_speed"),
  MOVEMENT_EFFICIENCY(VER_1_21, 0.0, "generic.movement_efficiency"),
  WATER_MOVEMENT_EFFICIENCY(VER_1_21, 0.0, "generic.water_movement_efficiency"),
  AIR_DRAG_MODIFIER(VER_26_2, 1.0, "generic.air_drag_modifier"),
  BOUNCINESS(VER_26_2, 0.0, "generic.bounciness"),
  FRICTION_MODIFIER(VER_26_2, 1.0, "generic.friction_modifier"),
  // Only defined explicitly on flying mounts, never part of the player's default attributes.
  FLYING_SPEED(Integer.MAX_VALUE, 0.4, "generic.flying_speed", "generic.flyingSpeed");

  private static final Map<String, AttributeType> BY_KEY = new HashMap<>();
  private static final Map<String, AttributeType> BY_LEGACY_WIRE_KEY = new HashMap<>();
  static {
    for (AttributeType attribute : values()) {
      BY_KEY.put(attribute.legacyKey, attribute);
      BY_KEY.put(attribute.prefixedKey, attribute);
      BY_KEY.put(attribute.modernKey, attribute);
      BY_KEY.put(attribute.legacyKey.substring(attribute.legacyKey.indexOf('.') + 1), attribute);
      BY_LEGACY_WIRE_KEY.put(attribute.legacyKey.toLowerCase(Locale.ROOT), attribute);
    }
    BY_LEGACY_WIRE_KEY.put("horse.jumpstrength", JUMP_STRENGTH);
    BY_KEY.put("horse.jumpStrength", JUMP_STRENGTH);
    BY_KEY.put("horse.jump_strength", JUMP_STRENGTH);
  }

  private final double defaultValue;
  private final int firstProtocol;
  private final String legacyKey;
  private final String prefixedKey;
  private final String modernKey;

  AttributeType(int firstProtocol, double defaultValue, String prefixedKey) {
    this(firstProtocol, defaultValue, prefixedKey, prefixedKey);
  }

  AttributeType(int firstProtocol, double defaultValue, String prefixedKey, String legacyKey) {
    this.firstProtocol = firstProtocol;
    this.defaultValue = defaultValue;
    this.legacyKey = legacyKey;
    this.prefixedKey = prefixedKey;
    this.modernKey = prefixedKey.substring(prefixedKey.indexOf('.') + 1);
  }

  public double defaultValue() {
    return defaultValue;
  }

  public boolean supportedBy(int protocol) {
    return protocol >= firstProtocol;
  }

  public String keyFor(int protocol) {
    if (protocol < VER_1_16) {
	    return legacyKey;
    }
    return protocol < VER_1_21_2 ? prefixedKey : modernKey;
  }

  public static AttributeType byKey(String key) {
    return BY_KEY.get(vanillaPath(key));
  }

  public static AttributeType byWireKey(String key, int protocol) {
    if (protocol < VER_1_16) {
	    return BY_LEGACY_WIRE_KEY.get(key.toLowerCase(Locale.ROOT));
    }
    String path = vanillaPath(key);
    if (protocol < VER_1_20_5 && "horse.jump_strength".equals(path)) {
      return JUMP_STRENGTH;
    }
    AttributeType type = BY_KEY.get(path);
    return type != null && type.keyFor(protocol).equals(path) ? type : null;
  }

  private static String vanillaPath(String key) {
    return key.startsWith("minecraft:") ? key.substring("minecraft:".length()) : key;
  }
}

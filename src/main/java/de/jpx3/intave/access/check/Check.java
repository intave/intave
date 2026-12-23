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

package de.jpx3.intave.access.check;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * An alphabetically-sorted enumerator of all check-names in Intave
 */
public enum Check {
  AUTOCLICKER("Autoclicker", "clickpatterns", "clickspeedlimiter"),
  CLOUD("Cloud"),
  FILTER("Filter", "filters"),
  HITBOX("Hitbox", "attackraytrace"),
  INTERACTION("Interaction", "interactionraytrace", "breakspeedlimiter"),
  INVENTORY("Inventory", "inventoryclickanalysis", "inventoryanalysis"),
  KILLAURA("Killaura", "heuristics"),
  MOVEMENT("Movement", "physics"),
  PROTOCOL("Protocol", "protocolscanner"),
  SCAFFOLD("Scaffold", "placementanalysis"),
  TIMER("Timer");

  // Keep existing API field references valid across the rename.
  @Deprecated public static final Check ATTACK_RAYTRACE = HITBOX;
  @Deprecated public static final Check BREAK_SPEED_LIMITER = INTERACTION;
  @Deprecated public static final Check CLICK_PATTERNS = AUTOCLICKER;
  @Deprecated public static final Check CLICK_SPEED_LIMITER = AUTOCLICKER;
  @Deprecated public static final Check FILTERS = FILTER;
  @Deprecated public static final Check HEURISTICS = KILLAURA;
  @Deprecated public static final Check INTERACTION_RAYTRACE = INTERACTION;
  @Deprecated public static final Check INVENTORY_CLICK_ANALYSIS = INVENTORY;
  @Deprecated public static final Check PHYSICS = MOVEMENT;
  @Deprecated public static final Check PLACEMENT_ANALYSIS = SCAFFOLD;
  @Deprecated public static final Check PROTOCOL_SCANNER = PROTOCOL;

  private static final Map<String, Check> LOOKUP_MAP = new HashMap<>();

  static {
    for (Check value : values()) {
      LOOKUP_MAP.put(value.key, value);
      for (String legacyName : value.legacyNames) {
        LOOKUP_MAP.put(legacyName, value);
      }
    }
  }

  private final String typeName;
  private final String key;
  private final String[] legacyNames;

  Check(String name, String... legacyNames) {
    this.typeName = name;
    this.key = name.toLowerCase(Locale.ROOT);
    this.legacyNames = legacyNames;
  }

  public static Check fromName(String name) {
    return LOOKUP_MAP.get(name.toLowerCase(Locale.ROOT));
  }

  public static String canonicalKey(String name) {
    Check check = fromName(name);
    return check == null ? name.toLowerCase(Locale.ROOT) : check.key;
  }

  public static String canonicalThreshold(String name, String threshold) {
    if (threshold == null) {
      threshold = "thresholds";
    }
    if ("clickspeedlimiter".equalsIgnoreCase(name)) {
      return "speed-limit." + threshold;
    }
    if ("break-speed.thresholds".equalsIgnoreCase(threshold) && fromName(name) == INTERACTION) {
      return "thresholds";
    }
    return threshold;
  }

  public String typeName() {
    return typeName;
  }
}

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

package de.jpx3.intave.check.movement;

import de.jpx3.intave.check.CheckConfiguration.CheckSettings;

final class MovementSettings {
  private final boolean highToleranceMode;
  private final boolean resetItemUsage;
  private final boolean closeInventory;
  private final boolean refreshNearbyBlocks;
  private final boolean enforceItemSlowdown;

  MovementSettings(CheckSettings settings) {
    this.highToleranceMode = settings.boolBy("high-tolerance", false);
    boolean grouped = settings.has("on-detection");
    this.resetItemUsage = settings.boolBy(grouped ? "on-detection.reset-item-usage" : "reset-item-usage", true);
    this.closeInventory = readCloseInventory(settings, grouped ? "on-detection.close-inventory" : "inventory-close-mode");
    this.refreshNearbyBlocks = settings.boolBy(grouped ? "on-detection.refresh-nearby-blocks" : "refresh-nearby-blocks-on-detection", true);
    this.enforceItemSlowdown = settings.boolBy("enforce-item-slowdown", true);
  }

  private static boolean readCloseInventory(CheckSettings settings, String key) {
    try {
      String mode = settings.stringBy(key, "true");
      return "true".equalsIgnoreCase(mode) || "silent".equalsIgnoreCase(mode);
    } catch (ClassCastException ignored) {
      return settings.boolBy(key, true);
    }
  }

  boolean highToleranceMode() {
    return highToleranceMode;
  }

  boolean resetItemUsage() {
    return resetItemUsage;
  }

  boolean closeInventory() {
    return closeInventory;
  }

  boolean refreshNearbyBlocks() {
    return refreshNearbyBlocks;
  }

  boolean enforceItemSlowdown() {
    return enforceItemSlowdown;
  }
}

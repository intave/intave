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

package de.jpx3.intave.module.tracker.entity;

public enum HitboxChangeCause {
  LERP("Lerp (client tick)"),
  SNAP_RECONCILE("Snap reconcile (client tick)"),
  CLIENT_TICK_DIMENSIONS("Dimensions (client tick)"),
  RELATIVE_MOVE("Relative move"),
  TELEPORT("Teleport"),
  POSITION_SYNC("Position sync"),
  METADATA_DIMENSIONS("Metadata resize"),
  SCALE_ATTRIBUTE("Scale attribute"),
  LEGACY_SLEEP("Legacy sleep"),
  SPAWN("Spawn"),
  TYPE_CHANGE("Type change");

  private final String label;

  HitboxChangeCause(String label) {
    this.label = label;
  }

  public String label() {
    return label;
  }
}

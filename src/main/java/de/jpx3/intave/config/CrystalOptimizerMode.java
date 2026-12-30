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

package de.jpx3.intave.config;

public enum CrystalOptimizerMode {
  ALLOW,
  DETECT,
  DETECT_AND_BLOCK;

  public static CrystalOptimizerMode from(ConfigSection settings) {
    String value = settings.getString("compatibility.crystal-optimizers", DETECT_AND_BLOCK.name()).trim();
    for (CrystalOptimizerMode mode : values()) {
      if (mode.name().equalsIgnoreCase(value)) {
        return mode;
      }
    }
    return DETECT_AND_BLOCK;
  }
}

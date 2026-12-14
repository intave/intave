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

package de.jpx3.intave.math;

public final class SinusCache {
  private static final double MODERN_SCALE = 10430.378350470453D;
  private static final float[] SIN_TABLE_FAST = new float[4096];

  /**
   * A table of sin values computed from 0 (inclusive) to 2*pi (exclusive), with steps of 2*PI / 65536.
   */
  private static final float[] SIN_TABLE = new float[65536];

  /**
   * sin looked up in a table
   */
  public static float sin(float value, boolean fastMath) {
    return fastMath
      ? SIN_TABLE_FAST[(int) (value * 651.8986F) & 4095]
      : SIN_TABLE[(int) (value * 10430.378F) & 65535];
  }

  /**
   * cos looked up in the sin table with the appropriate offset
   */
  public static float cos(float value, boolean fastMath) {
    return fastMath
      ? SIN_TABLE_FAST[(int) ((value + (float) Math.PI / 2F) * 651.8986F) & 4095]
      : SIN_TABLE[(int) (value * 10430.378F + 16384.0F) & 65535];
  }

  // Mth uses a double index calculation and a long cast starting in 1.21.11.
  public static float modernSin(double radians, boolean rounded) {
    if (!rounded) return SIN_TABLE[(int) ((long) (radians * MODERN_SCALE) & 65535L)];
    float value = roundedSin(Math.abs(radians) * MODERN_SCALE);
    return radians >= 0.0D ? value : -value;
  }

  public static float modernCos(double radians, boolean rounded) {
    if (!rounded) return SIN_TABLE[(int) ((long) (radians * MODERN_SCALE + 16384.0D) & 65535L)];
    return roundedSin(Math.abs(radians) * MODERN_SCALE + 16384.0D);
  }

  // 26.4 rounds to the nearest index and sets the half-turn entry to exactly zero.
  private static float roundedSin(double index) {
    int i = (int) ((long) (index + 0.5D) & 65535L);
    return i == 32768 ? 0.0F : SIN_TABLE[i];
  }

  public static void setup() {
  }

  static {
    for (int i = 0; i < 65536; ++i) {
      SIN_TABLE[i] = (float) Math.sin((double) i * Math.PI * 2.0D / 65536.0D);
    }
    // 1.8.9 optifine H5
    for (int i = 0; i < 4096; ++i) {
      SIN_TABLE_FAST[i] = roundToFloat(Math.sin((double) i * Math.PI * 2d / 4096d));
    }
  }

  private static float roundToFloat(double d) {
    return (float) ((double) Math.round(d * 100000000) / 100000000);
  }
}

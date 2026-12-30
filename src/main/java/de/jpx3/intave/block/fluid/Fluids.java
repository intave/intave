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

package de.jpx3.intave.block.fluid;

import de.jpx3.intave.user.User;

public final class Fluids {
  private static final Fluid[] WATER = new Fluid[16];
  private static final Fluid[] LAVA = new Fluid[16];
  public static final Fluid WATER_SOURCE;

  private static final FluidFlow v8Fluidflow = new v8Fluidflow();
  private static final FluidFlow v13Fluidflow = new v13Fluidflow();

  static {
    for (int level = 0; level < WATER.length; level++) {
      // Falling levels retain their block metadata but all contain eight units of fluid.
      boolean falling = level >= 8;
      float height = (falling ? 8 : 8 - level) / 9.0F;
      WATER[level] = Water.of(height, level, falling);
      LAVA[level] = Lava.of(height, level, falling);
    }
    WATER_SOURCE = WATER[0];
  }

  public static Fluid water(int level) {
    return WATER[level];
  }

  public static Fluid lava(int level) {
    return LAVA[level];
  }

  public static FluidFlow suitableFluidflowFor(User user) {
    return user.meta().protocol().aquaticUpdate() ? v13Fluidflow : v8Fluidflow;
  }

  public static FluidFlow anyWaterflow() {
    return v8Fluidflow;
  }
}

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

package de.jpx3.intave.player.effect;

import de.jpx3.intave.share.MinecraftKey;

public final class Effect {
  public static final MinecraftKey SPEED = MinecraftKey.withDefaultNamespace("speed");
  public static final MinecraftKey SLOWNESS = MinecraftKey.withDefaultNamespace("slowness");
  public static final MinecraftKey JUMP_BOOST = MinecraftKey.withDefaultNamespace("jump_boost");
  public static final MinecraftKey LEVITATION = MinecraftKey.withDefaultNamespace("levitation");
  public static final MinecraftKey SLOW_FALLING = MinecraftKey.withDefaultNamespace("slow_falling");
  public static final MinecraftKey DOLPHINS_GRACE = MinecraftKey.withDefaultNamespace("dolphins_grace");
  public static final MinecraftKey WEAVING = MinecraftKey.withDefaultNamespace("weaving");

  private final static Effect EMPTY = new Effect(0, 0, false, 0L);

  private final int amplifier;
  private final int duration;
  private final boolean ambient;
  private final long appliedTick;

  public Effect(int amplifier, int duration, boolean ambient, long appliedTick) {
    this.amplifier = amplifier;
    this.duration = duration;
    this.ambient = ambient;
    this.appliedTick = appliedTick;
  }

  public int amplifier() {
    return amplifier;
  }

  public int level() {
    return this == EMPTY ? 0 : amplifier + 1;
  }

  public int durationAt(long tick) {
    return duration <= 0 ? duration : (int) Math.max(0L, duration - (tick - appliedTick));
  }

  public boolean ambient() {
    return ambient;
  }

  public static Effect empty() {
    return EMPTY;
  }
}

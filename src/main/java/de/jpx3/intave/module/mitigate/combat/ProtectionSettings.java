/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.module.mitigate.combat;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import de.jpx3.intave.codec.StreamCodec;

import java.util.Objects;

import static de.jpx3.intave.codec.JsonStreamCodecs.DOUBLE;
import static de.jpx3.intave.codec.JsonStreamCodecs.LONG;
import static de.jpx3.intave.codec.JsonStreamCodecs.enumCodec;
import static de.jpx3.intave.codec.JsonStreamCodecs.nullable;

public final class ProtectionSettings extends CombatSettings {
  public enum Mode {
    STRENGTHEN_ARMOR("dmg/armor"),
    WEAKEN_ARMOR("dmg/armor/ineffective"),
    WEAKEN_BLOCKING("dmg/blocking");

    final String reason;

    Mode(String reason) {
      this.reason = reason;
    }
  }

  public static final StreamCodec<JsonReader, JsonWriter, ProtectionSettings> JSON_CODEC =
    new JsonFields<ProtectionSettings, Builder>()
      .field("mode", nonNull(enumCodec(Mode.class)), settings -> settings.mode, Builder::mode)
      .common(nullable(LONG))
      .field("strength", DOUBLE, settings -> settings.strength, Builder::strength)
      .field("flatAdjustment", DOUBLE, settings -> settings.flatAdjustment, Builder::flatAdjustment)
      .field("threshold", nullable(DOUBLE), settings -> settings.threshold, Builder::threshold)
      .field("damageFraction", nullable(DOUBLE), settings -> settings.damageFraction, Builder::damageFraction)
      .field("protectionFraction", nullable(DOUBLE), settings -> settings.protectionFraction, Builder::protectionFraction)
      .field("minimumAdjustment", nullable(DOUBLE), settings -> settings.minimumAdjustment, Builder::minimumAdjustment)
      .field("maximumAdjustment", nullable(DOUBLE), settings -> settings.maximumAdjustment, Builder::maximumAdjustment)
      .field("retainedProtection", nullable(DOUBLE), settings -> settings.retainedProtection, Builder::retainedProtection)
      .codec(Builder::new, Builder::build);

  public final Mode mode;
  public final double strength;
  public final double flatAdjustment;
  public final double threshold;
  public final double damageFraction;
  public final double protectionFraction;
  public final double minimumAdjustment;
  public final Double maximumAdjustment;
  public final double retainedProtection;

  private ProtectionSettings(Builder builder) {
    super(builder);
    mode = builder.mode;
    strength = builder.strength;
    flatAdjustment = builder.flatAdjustment;
    threshold = builder.threshold;
    damageFraction = builder.damageFraction;
    protectionFraction = builder.protectionFraction;
    minimumAdjustment = builder.minimumAdjustment;
    maximumAdjustment = builder.maximumAdjustment;
    retainedProtection = builder.retainedProtection;
  }

  public static Builder builder(Mode mode) {
    return new Builder().mode(mode);
  }

  double adjust(double damage, double modifier) {
    double absorbed = -modifier;
    if (absorbed <= threshold || strength == 0) {
      return modifier;
    }
    double remaining = Math.max(0, damage - absorbed);
    double amount = flatAdjustment + remaining * damageFraction + absorbed * protectionFraction;
    amount = Math.max(minimumAdjustment, amount);
    if (maximumAdjustment != null) {
      amount = Math.min(maximumAdjustment, amount);
    }
    if (mode == Mode.STRENGTHEN_ARMOR) {
      return modifier - Math.min(remaining, strength * amount);
    }
    return modifier + Math.min(Math.max(0, absorbed - retainedProtection), strength * amount);
  }

  public static final class Builder extends CombatSettings.Builder<Builder> {
    private Mode mode = Mode.STRENGTHEN_ARMOR;
    private double strength = 1;
    private double flatAdjustment;
    private double threshold = 2;
    private double damageFraction = 0.33;
    private double protectionFraction;
    private double minimumAdjustment;
    private Double maximumAdjustment = 1d;
    private double retainedProtection;

    private Builder() {
      super(80_000);
    }

    private Builder mode(Mode mode) {
      this.mode = Objects.requireNonNull(mode, "mode");
      if (mode == Mode.WEAKEN_ARMOR) {
        durationMillis(40_000);
        minimumAdjustment = 1;
        maximumAdjustment = null;
        retainedProtection = 1;
      } else if (mode == Mode.WEAKEN_BLOCKING) {
        durationMillis(15_000);
        threshold = 0;
        damageFraction = 0;
        protectionFraction = 1;
        maximumAdjustment = null;
      }
      return this;
    }

    public Builder strength(double value) {
      strength = nonNegative("strength", value);
      return this;
    }

    public Builder flatAdjustment(double value) {
      flatAdjustment = nonNegative("flatAdjustment", value);
      return this;
    }

    public Builder threshold(double value) {
      threshold = nonNegative("threshold", value);
      return this;
    }

    public Builder damageFraction(double value) {
      damageFraction = nonNegative("damageFraction", value);
      return this;
    }

    public Builder protectionFraction(double value) {
      protectionFraction = nonNegative("protectionFraction", value);
      return this;
    }

    public Builder minimumAdjustment(double value) {
      minimumAdjustment = nonNegative("minimumAdjustment", value);
      return this;
    }

    public Builder maximumAdjustment(double value) {
      maximumAdjustment = nonNegative("maximumAdjustment", value);
      return this;
    }

    public Builder retainedProtection(double value) {
      retainedProtection = nonNegative("retainedProtection", value);
      return this;
    }

    public ProtectionSettings build() {
      if (maximumAdjustment != null && maximumAdjustment < minimumAdjustment) {
        throw new IllegalArgumentException("maximumAdjustment must be at least minimumAdjustment");
      }
      return new ProtectionSettings(this);
    }
  }
}

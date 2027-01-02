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

import static de.jpx3.intave.codec.JsonStreamCodecs.DOUBLE;
import static de.jpx3.intave.codec.JsonStreamCodecs.INTEGER;

public final class BurnLongerSettings extends CombatSettings {
  public static final StreamCodec<JsonReader, JsonWriter, BurnLongerSettings> JSON_CODEC =
    new JsonFields<BurnLongerSettings, Builder>().common()
      .field("multiplier", DOUBLE, settings -> settings.multiplier, Builder::multiplier)
      .field("extraSeconds", INTEGER, settings -> settings.extraSeconds, Builder::extraSeconds)
      .field("minimumSeconds", INTEGER, settings -> settings.minimumSeconds, Builder::minimumSeconds)
      .field("maximumSeconds", INTEGER, settings -> settings.maximumSeconds, Builder::maximumSeconds)
      .codec(Builder::new, Builder::build);

  public final double multiplier;
  public final int extraSeconds;
  public final int minimumSeconds;
  public final int maximumSeconds;

  private BurnLongerSettings(Builder builder) {
    super(builder);
    multiplier = builder.multiplier;
    extraSeconds = builder.extraSeconds;
    minimumSeconds = builder.minimumSeconds;
    maximumSeconds = builder.maximumSeconds;
  }

  public static Builder builder() {
    return new Builder();
  }

  int extendedDuration(double seconds) {
    double duration = seconds * multiplier + extraSeconds;
    return (int) Math.max(minimumSeconds, Math.min(maximumSeconds, duration));
  }

  public static final class Builder extends CombatSettings.Builder<Builder> {
    private double multiplier = 1.3;
    private int extraSeconds;
    private int minimumSeconds;
    private int maximumSeconds = Integer.MAX_VALUE;

    private Builder() {
      super(120_000);
    }

    public Builder multiplier(double multiplier) {
      this.multiplier = nonNegative("multiplier", multiplier);
      return this;
    }

    public Builder extraSeconds(int extraSeconds) {
      if (extraSeconds < 0) {
        throw new IllegalArgumentException("extraSeconds must be non-negative");
      }
      this.extraSeconds = extraSeconds;
      return this;
    }

    public Builder minimumSeconds(int minimumSeconds) {
      this.minimumSeconds = minimumSeconds;
      return this;
    }

    public Builder maximumSeconds(int maximumSeconds) {
      this.maximumSeconds = maximumSeconds;
      return this;
    }

    public BurnLongerSettings build() {
      if (minimumSeconds < 0 || maximumSeconds < minimumSeconds) {
        throw new IllegalArgumentException("Invalid burn duration range");
      }
      return new BurnLongerSettings(this);
    }
  }
}

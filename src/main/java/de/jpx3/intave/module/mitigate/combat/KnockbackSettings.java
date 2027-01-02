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

import com.google.common.collect.ImmutableList;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import de.jpx3.intave.codec.StreamCodec;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static de.jpx3.intave.codec.JsonStreamCodecs.DOUBLE;
import static de.jpx3.intave.codec.JsonStreamCodecs.INTEGER;
import static de.jpx3.intave.codec.JsonStreamCodecs.LONG;
import static de.jpx3.intave.codec.JsonStreamCodecs.booleanField;
import static de.jpx3.intave.codec.JsonStreamCodecs.field;
import static de.jpx3.intave.codec.JsonStreamCodecs.listCodecOf;
import static de.jpx3.intave.codec.JsonStreamCodecs.nullable;
import static de.jpx3.intave.codec.JsonStreamCodecs.object;

public final class KnockbackSettings extends CombatSettings {
  public static final StreamCodec<JsonReader, JsonWriter, KnockbackSettings> JSON_CODEC =
    new JsonFields<KnockbackSettings, Builder>().common()
      .field("applied", nullable(Applied.JSON_CODEC), settings -> settings.applied, Builder::applied)
      .field("received", nullable(Received.JSON_CODEC), settings -> settings.received, Builder::received)
      .codec(Builder::new, Builder::build);

  public final @Nullable Applied applied;
  public final @Nullable Received received;

  private KnockbackSettings(Builder builder) {
    super(builder);
    applied = builder.applied;
    received = builder.received;
  }

  public static Builder builder() {
    return new Builder();
  }

  public static final class Builder extends CombatSettings.Builder<Builder> {
    private Applied applied;
    private Received received;

    private Builder() {
      super(80_000);
    }

    public Builder applied(@Nullable Applied applied) {
      this.applied = applied;
      return this;
    }

    public Builder received(@Nullable Received received) {
      this.received = received;
      return this;
    }

    public KnockbackSettings build() {
      if (applied == null && received == null) {
        throw new IllegalArgumentException("Configure applied or received knockback");
      }
      return new KnockbackSettings(this);
    }
  }

  public static final class Applied {
    private static final List<Double> DEFAULT_FACTORS = ImmutableList.of(0.8, 0.6, 0.36);
    public static final StreamCodec<JsonReader, JsonWriter, Applied> JSON_CODEC = object(
      field("horizontalMultipliers", listCodecOf(DOUBLE), settings -> settings.horizontalMultipliers, DEFAULT_FACTORS),
      field("verticalMultiplier", DOUBLE, settings -> settings.verticalMultiplier, 1d),
      field("swingWindowMillis", LONG, settings -> settings.swingWindowMillis, 1_000L),
      field("maxYawDegrees", DOUBLE, settings -> settings.maxYawDegrees, 60d),
      Applied::new
    );

    public final List<Double> horizontalMultipliers;
    public final double verticalMultiplier;
    public final long swingWindowMillis;
    public final double maxYawDegrees;

    public Applied(List<Double> horizontalMultipliers, double verticalMultiplier, long swingWindowMillis, double maxYawDegrees) {
      if (horizontalMultipliers.isEmpty()) {
        throw new IllegalArgumentException("Provide at least one horizontal multiplier");
      }
      for (double multiplier : horizontalMultipliers) {
        nonNegative("horizontalMultiplier", multiplier);
      }
      if (swingWindowMillis < 0 || !(maxYawDegrees >= 0 && maxYawDegrees <= 180)) {
        throw new IllegalArgumentException("Invalid swing window or yaw tolerance");
      }
      this.horizontalMultipliers = ImmutableList.copyOf(horizontalMultipliers);
      this.verticalMultiplier = nonNegative("verticalMultiplier", verticalMultiplier);
      this.swingWindowMillis = swingWindowMillis;
      this.maxYawDegrees = maxYawDegrees;
    }

    double sampleMultiplier() {
      return sample(horizontalMultipliers);
    }
  }

  public static final class Received {
    public static final StreamCodec<JsonReader, JsonWriter, Received> JSON_CODEC = object(
      field("horizontalMultiplier", nullable(DOUBLE), settings -> settings.horizontalMultiplier, null),
      field("verticalMultiplier", DOUBLE, settings -> settings.verticalMultiplier, 1d),
      field("spread", DOUBLE, settings -> settings.spread, 0.333),
      field("maximumIncrease", DOUBLE, settings -> settings.maximumIncrease, 0.6),
      field("tokenCapacity", INTEGER, settings -> settings.tokenCapacity, 6),
      field("refillMillis", LONG, settings -> settings.refillMillis, 10_000L),
      booleanField("refillOnKill", settings -> settings.refillOnKill, true),
      Received::new
    );

    public final @Nullable Double horizontalMultiplier;
    public final double verticalMultiplier;
    public final double spread;
    public final double maximumIncrease;
    public final int tokenCapacity;
    public final long refillMillis;
    public final boolean refillOnKill;

    public Received(
      @Nullable Double horizontalMultiplier, double verticalMultiplier, double spread, double maximumIncrease,
      int tokenCapacity, long refillMillis, boolean refillOnKill
    ) {
      if (tokenCapacity < 1 || refillMillis < 0) {
        throw new IllegalArgumentException("Token capacity must be positive and refill time non-negative");
      }
      this.horizontalMultiplier = horizontalMultiplier == null ? null : nonNegative("horizontalMultiplier", horizontalMultiplier);
      this.verticalMultiplier = nonNegative("verticalMultiplier", verticalMultiplier);
      this.spread = nonNegative("spread", spread);
      this.maximumIncrease = nonNegative("maximumIncrease", maximumIncrease);
      this.tokenCapacity = tokenCapacity;
      this.refillMillis = refillMillis;
      this.refillOnKill = refillOnKill;
    }

    /** A fixed multiplier replaces the speed-dependent curve and its random spread. */
    double multiplierFor(double horizontalSpeed) {
      if (horizontalMultiplier != null) {
        return horizontalMultiplier;
      }
      double speed = Math.min(1, horizontalSpeed);
      double increase = ((-0.36565704 * speed + 1.19629782) * speed - 1.41612646) * speed + 0.65648595;
      if (spread > 0) {
        increase += ThreadLocalRandom.current().nextGaussian() * spread;
      }
      return 1 + Math.max(0, Math.min(maximumIncrease, increase));
    }
  }
}

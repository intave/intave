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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static de.jpx3.intave.codec.JsonStreamCodecs.DOUBLE;
import static de.jpx3.intave.codec.JsonStreamCodecs.STRING;
import static de.jpx3.intave.codec.JsonStreamCodecs.listCodecOf;
import static de.jpx3.intave.codec.JsonStreamCodecs.nullable;

public final class DamageReductionSettings extends CombatSettings {
  static final String BASE_DAMAGE = "base_damage";

  public static final StreamCodec<JsonReader, JsonWriter, DamageReductionSettings> JSON_CODEC =
    new JsonFields<DamageReductionSettings, Builder>().common()
      .field("conditions", listCodecOf(STRING), DamageReductionSettings::conditions, (builder, names) -> names.forEach(builder::when))
      .field("formula", nonNull(STRING), DamageReductionSettings::formula, Builder::formula)
      .field("multiplier", DOUBLE, settings -> settings.multiplier, Builder::multiplier)
      .field("subtract", DOUBLE, settings -> settings.subtract, Builder::subtract)
      .field("minimumDamage", DOUBLE, settings -> settings.minimumDamage, Builder::minimumDamage)
      .field("maximumDamage", nullable(DOUBLE), settings -> settings.maximumDamage, Builder::maximumDamage)
      .field("reductionFraction", DOUBLE, settings -> settings.reductionFraction, Builder::reductionFraction)
      .field("multiplierSpread", DOUBLE, settings -> settings.multiplierSpread, Builder::multiplierSpread)
      .field("matchingArmorMultiplierSpread", nullable(DOUBLE), settings -> settings.matchingArmorMultiplierSpread,
        Builder::matchingArmorMultiplierSpread)
      .codec(Builder::new, Builder::build);

  private final List<String> conditions;
  private final String formula;
  private final double multiplier;
  private final double multiplierSpread;
  private final Double matchingArmorMultiplierSpread;
  private final double reductionFraction;
  private final double subtract;
  private final double minimumDamage;
  private final Double maximumDamage;

  public DamageReductionSettings(double maximumDamage) {
    this(builder().maximumDamage(maximumDamage));
  }

  private DamageReductionSettings(Builder builder) {
    super(builder);
    multiplierSpread = builder.multiplierSpread;
    matchingArmorMultiplierSpread = builder.matchingArmorMultiplierSpread;
    reductionFraction = builder.reductionFraction;
    conditions = ImmutableList.copyOf(builder.conditions);
    formula = builder.formula;
    multiplier = builder.multiplier;
    subtract = builder.subtract;
    minimumDamage = builder.minimumDamage;
    maximumDamage = builder.maximumDamage;
  }

  public static Builder builder() {
    return new Builder();
  }

  public List<String> conditions() {
    return conditions;
  }

  public String formula() {
    return formula;
  }

  double damageFor(DamageReductionMitigation.Hit hit, double formulaDamage) {
    double baseDamage = hit.baseDamage();
    double spread = matchingArmorMultiplierSpread != null && hit.hasMatchingArmor() ? matchingArmorMultiplierSpread : multiplierSpread;
    double scale = multiplier;
    if (spread > 0) {
      scale += Math.abs(ThreadLocalRandom.current().nextGaussian()) * spread;
    }
    double damage = formulaDamage * scale - subtract;
    if (!Double.isFinite(damage)) {
      return baseDamage;
    }
    double limit = maximumDamage == null ? baseDamage : Math.min(baseDamage, maximumDamage);
    double reduced = Math.min(limit, Math.max(minimumDamage, damage));
    return reductionFraction == 1 ? reduced : baseDamage - (baseDamage - reduced) * reductionFraction;
  }

  /** Damage is in points before armor. Apply the formula, multiply, subtract, then clamp without increasing the hit. */
  public static final class Builder extends CombatSettings.Builder<Builder> {
    private double multiplierSpread;
    private Double matchingArmorMultiplierSpread;
    private double reductionFraction = 1;
    private final List<String> conditions = new ArrayList<>();
    private String formula = BASE_DAMAGE;
    private double multiplier = 1;
    private double subtract;
    private double minimumDamage;
    private Double maximumDamage;

    private Builder() {
      super(0);
    }

    public Builder multiplierSpread(double spread) {
      multiplierSpread = nonNegative("multiplierSpread", spread);
      return this;
    }

    public Builder matchingArmorMultiplierSpread(double spread) {
      matchingArmorMultiplierSpread = nonNegative("matchingArmorMultiplierSpread", spread);
      return this;
    }

    public Builder reductionFraction(double value) {
      reductionFraction = fraction("reductionFraction", value);
      return this;
    }

    public Builder when(String condition) {
      conditions.add(ruleName(condition));
      return this;
    }

    public Builder formula(String formula) {
      this.formula = ruleName(formula);
      return this;
    }

    private static String ruleName(String name) {
      if (name == null || name.trim().isEmpty()) {
        throw new IllegalArgumentException("A damage rule needs a name");
      }
      return name.trim();
    }

    public Builder multiplier(double multiplier) {
      this.multiplier = nonNegative("multiplier", multiplier);
      return this;
    }

    public Builder subtract(double damage) {
      this.subtract = nonNegative("subtract", damage);
      return this;
    }

    public Builder minimumDamage(double damage) {
      this.minimumDamage = nonNegative("minimumDamage", damage);
      return this;
    }

    public Builder maximumDamage(double damage) {
      this.maximumDamage = nonNegative("maximumDamage", damage);
      return this;
    }

    public DamageReductionSettings build() {
      if (maximumDamage != null && minimumDamage > maximumDamage) {
        throw new IllegalArgumentException("minimumDamage must not exceed maximumDamage");
      }
      return new DamageReductionSettings(this);
    }
  }
}

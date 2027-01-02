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
import de.jpx3.intave.check.Check;
import de.jpx3.intave.codec.JsonStreamCodecs;
import de.jpx3.intave.codec.JsonStreamCodecs.JsonField;
import de.jpx3.intave.codec.JsonStreamCodecs.JsonValues;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.module.mitigate.MitigationConfig;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

import static de.jpx3.intave.codec.JsonStreamCodecs.DOUBLE;
import static de.jpx3.intave.codec.JsonStreamCodecs.LONG;

public abstract class CombatSettings extends MitigationConfig {
  private final long durationMillis;
  private final double chance;

  protected CombatSettings(Builder<?> builder) {
    super(builder.source);
    durationMillis = builder.durationMillis;
    chance = builder.chance;
  }

  @Override
  public final long durationMillis() {
    return durationMillis;
  }

  public final double chance() {
    return chance;
  }

  final boolean shouldApply() {
    return chance == 1 || (chance > 0 && ThreadLocalRandom.current().nextDouble() < chance);
  }

  static <V> V sample(List<V> choices) {
    return choices.get(ThreadLocalRandom.current().nextInt(choices.size()));
  }

  static double fraction(String name, double value) {
    if (!(value >= 0 && value <= 1)) {
      throw new IllegalArgumentException(name + " must be between 0 and 1");
    }
    return value;
  }

  static double nonNegative(String name, double value) {
    if (!Double.isFinite(value) || value < 0) {
      throw new IllegalArgumentException(name + " must be finite and non-negative");
    }
    return value;
  }

  static <V> StreamCodec<JsonReader, JsonWriter, V> nonNull(StreamCodec<JsonReader, JsonWriter, V> codec) {
    return codec.beforeAndAfter(value -> {
      if (value == null) {
        throw new IllegalArgumentException("Expected a non-null setting");
      }
      return value;
    }, Function.identity());
  }

  /** Apply only supplied fields so Java and JSON use the same defaults and validation. */
  static final class JsonFields<S extends CombatSettings, B extends Builder<B>> {
    private final List<JsonField<S, ?>> fields = new ArrayList<>();
    private final List<BiConsumer<B, JsonValues>> setters = new ArrayList<>();

    JsonFields<S, B> common() {
      return common(LONG);
    }

    JsonFields<S, B> common(StreamCodec<JsonReader, JsonWriter, Long> durationCodec) {
      return field(sourceField(), (builder, name) -> builder.source(sourceByName(name)))
        .field("durationMillis", durationCodec, CombatSettings::durationMillis, Builder::durationMillis)
        .field("chance", DOUBLE, CombatSettings::chance, Builder::chance);
    }

    <V> JsonFields<S, B> field(
      String name, StreamCodec<JsonReader, JsonWriter, V> codec, Function<S, V> getter, BiConsumer<B, V> setter
    ) {
      return field(JsonStreamCodecs.field(name, codec, getter, null), setter);
    }

    private <V> JsonFields<S, B> field(JsonField<S, V> field, BiConsumer<B, V> setter) {
      int index = fields.size();
      fields.add(field);
      setters.add((builder, values) -> {
        V value = values.value(index);
        if (value != null) {
          setter.accept(builder, value);
        }
      });
      return this;
    }

    @SuppressWarnings("unchecked")
    StreamCodec<JsonReader, JsonWriter, S> codec(Supplier<B> factory, Function<B, S> build) {
      JsonField<S, ?>[] properties = fields.toArray(new JsonField[0]);
      return JsonStreamCodecs.object(values -> {
        B builder = factory.get();
        for (BiConsumer<B, JsonValues> setter : setters) {
          setter.accept(builder, values);
        }
        return build.apply(builder);
      }, properties);
    }
  }

  public abstract static class Builder<B extends Builder<B>> {
    private Class<? extends Check> source;
    private long durationMillis;
    private double chance = 1;

    protected Builder(long durationMillis) {
      this.durationMillis = durationMillis;
    }

    @SuppressWarnings("unchecked")
    private B self() {
      return (B) this;
    }

    public final B source(@Nullable Class<? extends Check> source) {
      this.source = source;
      return self();
    }

    public final B durationMillis(long durationMillis) {
      if (durationMillis < 0) {
        throw new IllegalArgumentException("durationMillis must be non-negative");
      }
      this.durationMillis = durationMillis;
      return self();
    }

    public final B chance(double chance) {
      this.chance = fraction("chance", chance);
      return self();
    }
  }
}

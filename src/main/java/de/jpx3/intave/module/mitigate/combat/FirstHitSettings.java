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

public final class FirstHitSettings extends CombatSettings {
  public static final StreamCodec<JsonReader, JsonWriter, FirstHitSettings> JSON_CODEC =
    new JsonFields<FirstHitSettings, Builder>().common()
      .field("minimumReach", DOUBLE, settings -> settings.minimumReach, Builder::minimumReach)
      .codec(Builder::new, Builder::build);

  public final double minimumReach;

  private FirstHitSettings(Builder builder) {
    super(builder);
    minimumReach = builder.minimumReach;
  }

  public static Builder builder() {
    return new Builder();
  }

  public static final class Builder extends CombatSettings.Builder<Builder> {
    private double minimumReach = 2.8;

    private Builder() {
      super(60_000);
    }

    public Builder minimumReach(double minimumReach) {
      this.minimumReach = nonNegative("minimumReach", minimumReach);
      return this;
    }

    public FirstHitSettings build() {
      return new FirstHitSettings(this);
    }
  }
}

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

import static de.jpx3.intave.codec.JsonStreamCodecs.BOOLEAN;
import static de.jpx3.intave.codec.JsonStreamCodecs.INTEGER;

public final class HurtTimeSettings extends CombatSettings {
  public static final StreamCodec<JsonReader, JsonWriter, HurtTimeSettings> JSON_CODEC =
    new JsonFields<HurtTimeSettings, Builder>().common()
      .field("additionalTicks", INTEGER, settings -> settings.additionalTicks, Builder::additionalTicks)
      .field("changeDurationTicks", INTEGER, settings -> settings.changeDurationTicks, Builder::changeDurationTicks)
      .field("legacyOnly", BOOLEAN, settings -> settings.legacyOnly, Builder::legacyOnly)
      .codec(Builder::new, Builder::build);

  public final int additionalTicks;
  public final int changeDurationTicks;
  public final boolean legacyOnly;

  private HurtTimeSettings(Builder builder) {
    super(builder);
    additionalTicks = builder.additionalTicks;
    changeDurationTicks = builder.changeDurationTicks;
    legacyOnly = builder.legacyOnly;
  }

  public static Builder builder() {
    return new Builder();
  }

  public static final class Builder extends CombatSettings.Builder<Builder> {
    private int additionalTicks;
    private int changeDurationTicks = 1_600;
    private boolean legacyOnly = true;

    private Builder() {
      super(80_000);
    }

    public Builder additionalTicks(int additionalTicks) {
      this.additionalTicks = additionalTicks;
      return this;
    }

    public Builder changeDurationTicks(int changeDurationTicks) {
      if (changeDurationTicks <= 0) {
        throw new IllegalArgumentException("changeDurationTicks must be positive");
      }
      this.changeDurationTicks = changeDurationTicks;
      return this;
    }

    public Builder legacyOnly(boolean legacyOnly) {
      this.legacyOnly = legacyOnly;
      return this;
    }

    public HurtTimeSettings build() {
      return new HurtTimeSettings(this);
    }
  }
}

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

import java.util.Collections;
import java.util.List;

import static de.jpx3.intave.codec.JsonStreamCodecs.BOOLEAN;
import static de.jpx3.intave.codec.JsonStreamCodecs.INTEGER;
import static de.jpx3.intave.codec.JsonStreamCodecs.listCodecOf;

public final class AttackCancellationSettings extends CombatSettings {
  public static final StreamCodec<JsonReader, JsonWriter, AttackCancellationSettings> JSON_CODEC =
    new JsonFields<AttackCancellationSettings, Builder>().common()
      .field("intervalsMillis", listCodecOf(INTEGER), settings -> settings.intervalsMillis, Builder::intervalsMillis)
      .field("perTarget", BOOLEAN, settings -> settings.perTarget, Builder::perTarget)
      .field("legacyOnly", BOOLEAN, settings -> settings.legacyOnly, Builder::legacyOnly)
      .field("playersOnly", BOOLEAN, settings -> settings.playersOnly, Builder::playersOnly)
      .codec(Builder::new, Builder::build);

  /** Empty cancels every eligible hit. Repeated intervals give that delay more weight. */
  public final List<Integer> intervalsMillis;
  public final boolean perTarget;
  public final boolean legacyOnly;
  public final boolean playersOnly;

  private AttackCancellationSettings(Builder builder) {
    super(builder);
    intervalsMillis = builder.intervalsMillis;
    perTarget = builder.perTarget;
    legacyOnly = builder.legacyOnly;
    playersOnly = builder.playersOnly;
  }

  public static Builder builder() {
    return new Builder();
  }

  public static final class Builder extends CombatSettings.Builder<Builder> {
    private List<Integer> intervalsMillis = Collections.emptyList();
    private boolean perTarget = true;
    private boolean legacyOnly;
    private boolean playersOnly;

    private Builder() {
      super(5_000);
    }

    public Builder intervalsMillis(List<Integer> intervalsMillis) {
      for (Integer interval : intervalsMillis) {
        if (interval == null || interval < 0) {
          throw new IllegalArgumentException("Hit intervals must be non-negative");
        }
      }
      this.intervalsMillis = ImmutableList.copyOf(intervalsMillis);
      return this;
    }

    public Builder perTarget(boolean perTarget) {
      this.perTarget = perTarget;
      return this;
    }

    public Builder legacyOnly(boolean legacyOnly) {
      this.legacyOnly = legacyOnly;
      return this;
    }

    public Builder playersOnly(boolean playersOnly) {
      this.playersOnly = playersOnly;
      return this;
    }

    public AttackCancellationSettings build() {
      return new AttackCancellationSettings(this);
    }
  }
}

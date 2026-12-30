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

package de.jpx3.intave.module.correction;

import de.jpx3.intave.check.Check;

import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;

public final class Correction {
  private final Class<? extends Check> checkClass;
  private final CorrectionType type;
  private final String reason;
  private final String details;

  private Correction(Builder builder) {
    checkClass = builder.checkClass;
    type = builder.type;
    reason = builder.reason;
    details = builder.details;
  }

  /** Restored or manually applied mitigations may have no originating check. */
  @Nullable
  public Class<? extends Check> checkClass() {
    return checkClass;
  }

  public String checkName() {
    return checkDisplayName().toLowerCase(Locale.ROOT);
  }

  String checkDisplayName() {
    return checkClass == null ? "Mitigation" : checkClass.getSimpleName();
  }

  public CorrectionType type() {
    return type;
  }

  public String reason() {
    return reason;
  }

  public String details() {
    return details;
  }

  public static Builder builderFor(Class<? extends Check> checkClass) {
    return new Builder(Objects.requireNonNull(checkClass, "checkClass"));
  }

  public static Builder forUnattributedMitigation() {
    return new Builder(null);
  }

  public static final class Builder {
    private final Class<? extends Check> checkClass;
    private CorrectionType type;
    private String reason;
    private String details = "";

    private Builder(Class<? extends Check> checkClass) {
      this.checkClass = checkClass;
    }

    public Builder withType(CorrectionType type) {
      this.type = Objects.requireNonNull(type, "type");
      return this;
    }

    /** Use a stable reason for aggregation. Put values specific to this action in details. */
    public Builder withReason(String reason) {
      this.reason = reason.trim();
      return this;
    }

    public Builder withDetails(String details) {
      this.details = details.trim();
      return this;
    }

    public Correction build() {
      if (type == null || reason == null || reason.isEmpty()) {
        throw new IllegalStateException("A correction requires a type and reason");
      }
      return new Correction(this);
    }
  }
}

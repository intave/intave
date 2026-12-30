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

package de.jpx3.intave.version;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public enum VersionStatus {
  TEST("TEST"),
  OUTDATED("OUTDATED"),
  LATEST("LATEST"),
  STABLE("STABLE"),
  DISABLED("DISABLED"),
  INVALID("");

  private static final Map<String, VersionStatus> map = new HashMap<>();
  private final String typeName;

  static {
    for (VersionStatus value : values()) {
      map.put(value.typeName(), value);
    }
  }

  public static VersionStatus fromName(String name) {
    VersionStatus statusLookup = map.get(name.toUpperCase(Locale.ROOT));
    return statusLookup == null ? VersionStatus.INVALID : statusLookup;
  }

  VersionStatus(String typeName) {
    this.typeName = typeName;
  }

  public String typeName() {
    return typeName;
  }
}

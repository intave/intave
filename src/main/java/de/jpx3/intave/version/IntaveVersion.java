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

import de.jpx3.intave.IntaveLogger;

public final class IntaveVersion {
  private final String version;
  private final int versionInteger;
  private final long release;
  private final VersionStatus typeClassifier;

  public IntaveVersion(String version, long release, VersionStatus typeClassifier) {
    this.version = version;
    this.release = release;
    this.typeClassifier = typeClassifier;
    int val = 0;
    try {
      val = parseVersion(version);
    } catch (Exception exception) {
      IntaveLogger.report("Failed to parse the Intave version", exception);
    }
    this.versionInteger = val;
  }

  private int parseVersion(String version) {
    int build = 0;
    if (version.contains("-b")) {
      String[] split = version.split("-b");
      version = split[0];
      build = Integer.parseInt(split[1]);
    } else if (version.contains("-u")) {
      String[] split = version.split("-u");
      version = split[0];
      build = Integer.parseInt(split[1]);
    } else if (version.contains("-pre")) {
      String[] split = version.split("-pre");
      version = split[0];
      build = Integer.parseInt(split[1]);
    }
    String[] parts = version.split("\\.");
    int result = 0;
    for (String part : parts) {
      result = result * 10 + Integer.parseInt(part);
    }
    result = result * 10 + build;
    return result;
  }

  public String version() {
    return version;
  }

  public long release() {
    return release;
  }

  public VersionStatus typeClassifier() {
    return typeClassifier;
  }

  public boolean outdated() {
    return typeClassifier == VersionStatus.OUTDATED;
  }
}

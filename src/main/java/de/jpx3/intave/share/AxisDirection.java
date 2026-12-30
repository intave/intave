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

package de.jpx3.intave.share;

public enum AxisDirection {
  POSITIVE(1, "Towards positive"),
  NEGATIVE(-1, "Towards negative");

  private final int offset;
  private final String description;

  AxisDirection(int offset, String description) {
    this.offset = offset;
    this.description = description;
  }

  public int offset() {
    return this.offset;
  }

  public String toString() {
    return this.description;
  }
}

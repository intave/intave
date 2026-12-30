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

package de.jpx3.intave.check.combat.autoclicker;

public enum TickAction {
  NOTHING('_'),
  CLICK('C'),
  ATTACK('A'),
  PLACE('P');
  private final char representation;

  TickAction(char representation) {
    this.representation = representation;
  }

  public char repChar() {
    return representation;
  }
}

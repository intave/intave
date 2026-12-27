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

public enum TeamCollisionRule {
  ALWAYS("always"),
  NEVER("never"),
  PUSH_OTHER_TEAMS("pushOtherTeams"),
  PUSH_OWN_TEAM("pushOwnTeam");

  private final String wireName;

  TeamCollisionRule(String wireName) {
    this.wireName = wireName;
  }

  public static TeamCollisionRule fromName(String name) {
    for (TeamCollisionRule rule : values()) {
      if (rule.wireName.equals(name)) return rule;
    }
    return ALWAYS;
  }

  public static TeamCollisionRule fromId(int id) {
    switch (id) {
      case 1: return NEVER;
      case 2: return PUSH_OTHER_TEAMS;
      case 3: return PUSH_OWN_TEAM;
      default: return ALWAYS;
    }
  }

  public boolean permitsPush(boolean sameTeam) {
    // The client uses pushOwnTeam and pushOtherTeams to name the pushes it suppresses.
    return this == ALWAYS || (sameTeam ? this == PUSH_OTHER_TEAMS : this == PUSH_OWN_TEAM);
  }
}

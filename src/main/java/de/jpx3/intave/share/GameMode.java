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

public enum GameMode {
  NOT_SET(-1),
  SURVIVAL(0),
  CREATIVE(1),
  ADVENTURE(2),
  SPECTATOR(3);

  private final int id;

  GameMode(int id) {
    this.id = id;
  }

  public int id() {
    return id;
  }

  public static GameMode byId(int id) {
    for (GameMode mode : values()) {
      if (mode.id == id) return mode;
    }
    return NOT_SET;
  }

  public static GameMode fromBukkit(org.bukkit.GameMode gameMode) {
    switch (gameMode) {
      case SURVIVAL:
        return SURVIVAL;
      case CREATIVE:
        return CREATIVE;
      case ADVENTURE:
        return ADVENTURE;
      case SPECTATOR:
        return SPECTATOR;
      default:
        throw new IllegalArgumentException("Unable to resolve game mode " + gameMode);
    }
  }
}

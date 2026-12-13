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

package de.jpx3.intave.user;

import de.jpx3.intave.packet.injection.Binding;
import org.bukkit.entity.Player;

import java.util.function.BiFunction;

public final class UserFactory {
  public static User createFallback() {
    return new FallbackUser();
  }

  public static User createUserFor(Player player) {
    return new PlayerUser(player);
  }

  public static User createUserFor(Player player, Binding binding) {
    return new PlayerUser(player, binding);
  }

  public static User createTestUserFor(Player player) {
    return new TestUser(player, (usr, s) -> null);
  }

  public static User createTestUserFor(Player player, int protocolVersion) {
    return new TestUser(player, (usr, s) -> {
      if (s.equals("protocolVersion")) {
        return protocolVersion;
      }
      return null;
    });
  }

  public static User createTestUserFor(Player player, BiFunction<User, String, Object> function) {
    return new TestUser(player, function);
  }
}

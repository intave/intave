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

package de.jpx3.intave.user.i18n;

import de.jpx3.intave.user.UserRepository;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public interface MessageRecipient {
  String name();

  Language language();

  void sendMessage(String message);

  default String translation(String key, Object... args) {
    return language().text(key, args);
  }

  default void sendTranslatedMessage(String key, Object... args) {
    sendMessage(translation(key, args));
  }

  static MessageRecipient of(CommandSender sender) {
    if (sender instanceof Player) {
      return UserRepository.userOf((Player) sender);
    }
    return new MessageRecipient() {
      @Override
      public String name() {
        return sender.getName();
      }

      @Override
      public Language language() {
        return Language.ENGLISH;
      }

      @Override
      public void sendMessage(String message) {
        sender.sendMessage(message);
      }
    };
  }
}

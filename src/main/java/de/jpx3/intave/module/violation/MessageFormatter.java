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

package de.jpx3.intave.module.violation;

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.module.violation.placeholder.PlaceholderContext;
import de.jpx3.intave.module.violation.placeholder.Placeholders;
import de.jpx3.intave.module.violation.placeholder.TextContext;
import de.jpx3.intave.module.violation.placeholder.ViolationPlaceholderContext;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;

import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MessageFormatter {
  private static final Pattern COLOR_CODE = Pattern.compile("[&§]([0-9a-fk-orx])", Pattern.CASE_INSENSITIVE);
  private static final Pattern SELECTOR_OR_URL = Pattern.compile("(?<!\\S)@[a-z]\\[|(?i:https?://)[^\\s\"'<>]+");

  public static String resolveVerboseMessage(
    Player player, PlaceholderContext placeholderContext, ViolationOutputMode violationOutputMode
  ) {
    String messageLayout = resolveLayout(violationOutputMode.layoutPath());
    User user = UserRepository.userOf(player);
    String output = Placeholders.replacePlaceholders(
      messageLayout,
      Placeholders.PLUGIN_CONTEXT,
      Placeholders.SERVER_CONTEXT,
      user.userContext(),
      user.playerContext(),
      placeholderContext
    );
    output = ChatColor.translateAlternateColorCodes('&', output);
    output = output.trim().replace("  ", " ");
    return output;
  }

  public static String resolveNotifyReplacements(TextContext textContext) {
    String messageLayout = resolveLayout("notify");
    String output = Placeholders.replacePlaceholders(
      messageLayout,
      Placeholders.PLUGIN_CONTEXT,
      Placeholders.SERVER_CONTEXT,
      textContext
    );
    output = ChatColor.translateAlternateColorCodes('&', output);
    output = output.trim().replace("  ", " ");
    return output;
  }

  public static String resolveCommandReplacements(Player player, String command, ViolationPlaceholderContext violationPlaceholderContext) {
    User user = UserRepository.userOf(player);
    String output = Placeholders.replacePlaceholders(
      command,
      Placeholders.PLUGIN_CONTEXT,
      Placeholders.SERVER_CONTEXT,
      user.userContext(),
      user.playerContext(),
      violationPlaceholderContext
    );
    return replaceCommandColors(output.trim(), "§$1");
  }

  static String formatCommand(String command, Predicate<String> isPluginCommand) {
    String resolved = command.replace("{log-id}", "No Log-Id");
    int labelEnd = resolved.indexOf(' ');
    if (labelEnd < 0 || !COLOR_CODE.matcher(resolved).find(labelEnd)) {
      return resolved;
    }
    // Plugin commands interpret their own & codes. Minecraft takes its message arguments literally.
    String replacement = isPluginCommand.test(resolved.substring(0, labelEnd)) ? "&$1" : "";
    return replaceCommandColors(resolved, replacement);
  }

  private static String replaceCommandColors(String command, String replacement) {
    int start = command.indexOf(' ');
    if (start < 0) {
      return command;
    }
    StringBuilder result = new StringBuilder(command.length()).append(command, 0, start);
    Matcher literal = SELECTOR_OR_URL.matcher(command);
    while (literal.find(start)) {
      result.append(COLOR_CODE.matcher(command.substring(start, literal.start())).replaceAll(replacement));
      start = command.charAt(literal.start()) == '@' ? selectorEnd(command, literal.end()) : literal.end();
      result.append(command, literal.start(), start);
    }
    return result.append(COLOR_CODE.matcher(command.substring(start)).replaceAll(replacement)).toString();
  }

  // Selector filters can match exact strings containing color codes, quotes, and nested NBT lists.
  private static int selectorEnd(String command, int start) {
    int brackets = 1;
    char quote = 0;
    for (int i = start; i < command.length(); i++) {
      char c = command.charAt(i);
      if (quote != 0) {
        if (c == '\\') {
          i++;
        } else if (c == quote) {
          quote = 0;
        }
      } else if (c == '[') {
        brackets++;
      } else if (c == ']' && --brackets == 0) {
        return i + 1;
      } else if (c == '"' || c == '\'') {
        quote = c;
      }
    }
    return command.length();
  }

  private static String resolveLayout(String key) {
    return IntavePlugin.singletonInstance().settings().getString("layout." + key);
  }
}

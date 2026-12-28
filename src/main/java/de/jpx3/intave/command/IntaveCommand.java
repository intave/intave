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

package de.jpx3.intave.command;

import org.bukkit.Server;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Constructor;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public final class IntaveCommand {
  private static final String DEFAULT_NAME = "intave";
  private static final String ALIAS = "iac";
  private static final String NAMESPACE = DEFAULT_NAME + ":";
  public static final IntaveCommand DEFAULT = new IntaveCommand(DEFAULT_NAME, DEFAULT_NAME, true);

  private final String label;
  private final String path;
  private final Set<String> labels = new HashSet<>();

  private IntaveCommand(String name, String label, boolean hasAlias) {
    this.label = label;
    this.path = "/" + label;
    labels.add(label);
    labels.add(NAMESPACE + name);
    if (name.equals(DEFAULT_NAME)) {
      labels.add(NAMESPACE + ALIAS);
      if (hasAlias) {
        labels.add(ALIAS);
      }
    }
  }

  public static IntaveCommand register(Plugin plugin, String configuredName) throws ReflectiveOperationException {
    Server server = plugin.getServer();
    // Older Bukkit versions expose the command map only on CraftServer.
    CommandMap map = (CommandMap) server.getClass().getMethod("getCommandMap").invoke(server);
    String name = configuredName == null ? DEFAULT_NAME : configuredName.trim().toLowerCase(Locale.ROOT);
    if (name.startsWith("/")) {
      name = name.substring(1);
    }
    if (!name.matches("[\\p{L}\\p{N}_.+-]+")) {
      plugin.getLogger().warning("Invalid command name. Using /intave.");
      name = DEFAULT_NAME;
    }

    // Bukkit can retain the command when the same plugin instance is re-enabled.
    Command existing = map.getCommand(NAMESPACE + name);
    if (existing instanceof PluginCommand && ((PluginCommand) existing).getPlugin() == plugin) {
      return new IntaveCommand(name, existing.getLabel(), map.getCommand(ALIAS) == existing);
    }

    // PluginCommand has no public constructor, and plugin.yml cannot use runtime settings.
    Constructor<PluginCommand> constructor = PluginCommand.class.getDeclaredConstructor(String.class, Plugin.class);
    constructor.setAccessible(true);
    PluginCommand command = constructor.newInstance(name, plugin);
    if (DEFAULT_NAME.equals(name)) {
      command.setAliases(Collections.singletonList(ALIAS));
    }
    if (!map.register(plugin.getName(), command)) {
      plugin.getLogger().warning("/" + name + " is already registered. Use /" + command.getLabel() + " for Intave.");
    }
    return new IntaveCommand(name, command.getLabel(), map.getCommand(ALIAS) == command);
  }

  public String label() {
    return label;
  }

  public String path() {
    return path;
  }

  public boolean matches(String input) {
    String name = input.startsWith("/") ? input.substring(1) : input;
    return labels.contains(name.toLowerCase(Locale.ROOT));
  }

  /** Only rewrite configured commands. Old labels in player input may now belong to other plugins. */
  public String resolve(String command) {
    int space = command.indexOf(' ');
    String root = space < 0 ? command : command.substring(0, space);
    if (!DEFAULT.matches(root) || matches(root)) {
      return command;
    }
    String replacement = root.startsWith("/") ? path() : label;
    return replacement + command.substring(root.length());
  }
}

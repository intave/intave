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

import de.jpx3.intave.IntavePlugin;
import org.bukkit.Server;
import org.bukkit.command.SimpleCommandMap;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.logging.Logger;

public final class TestCommandRegistration implements AutoCloseable {
  public interface CommandServer extends Server {
    SimpleCommandMap getCommandMap();
  }

  private final IntaveCommand previous = IntavePlugin.command();
  private final Field field = IntavePlugin.class.getDeclaredField("command");
  final SimpleCommandMap map;

  public TestCommandRegistration(String name) throws ReflectiveOperationException {
    CommandServer server = (CommandServer) Proxy.newProxyInstance(CommandServer.class.getClassLoader(),
      new Class[]{CommandServer.class}, (proxy, method, args) -> {
        if (method.getName().equals("getCommandMap")) {
          return commandMap();
        }
        throw new AssertionError(method);
      });
    map = new SimpleCommandMap(server);
    Plugin plugin = (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(), new Class[]{Plugin.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "getServer" -> server;
        case "getName" -> "Intave";
        case "getLogger" -> Logger.getAnonymousLogger();
        default -> throw new AssertionError(method);
      });
    field.setAccessible(true);
    field.set(null, IntaveCommand.register(plugin, name));
  }

  private SimpleCommandMap commandMap() {
    return map;
  }

  @Override
  public void close() throws IllegalAccessException {
    field.set(null, previous);
  }
}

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

package de.jpx3.intave.klass;

import ac.intave.access.IntaveInternalException;
import de.jpx3.intave.klass.locate.Locate;
import org.bukkit.Bukkit;

import java.lang.reflect.Field;

public final class Lookup {
  private static final String VERSION;
  private static boolean failedToGetVersion = false;

  static {
    String l;
    try {
      l = Bukkit.getServer().getClass().getPackage().getName().substring(23);
    } catch (Exception exception) {
      l = "v1_8_R3";
//      System.out.println("Failed to get server version, defaulting to " + l);
//      System.out.println(Bukkit.getServer().getClass().getPackage().getName());
      failedToGetVersion = true;
    }
    VERSION = l;
  }

  private static final String CRAFT_BUKKIT_PREFIX = "org.bukkit.craftbukkit." + VERSION;

  public static Field serverField(String serverClassName, String fieldName) {
    return Locate.fieldByKey(serverClassName, fieldName);
  }

  public static Class<?> serverClass(String key) {
    return Locate.classByKey(key);
  }

  public static Class<?> craftBukkitClass(String className) {
    return classByName(appendCraftBukkitPrefixToClass(className));
  }

  private static <T> Class<T> classByName(String className) {
    try {
      //noinspection unchecked
      return (Class<T>) Class.forName(className);
    } catch (ClassNotFoundException exception) {
      throw new IntaveInternalException(exception);
    }
  }

  private static String appendCraftBukkitPrefixToClass(String className) {
    return failedToGetVersion ? "org.bukkit.craftbukkit." + className : CRAFT_BUKKIT_PREFIX + "." + className;
  }

  public static String version() {
    return VERSION;
  }
}

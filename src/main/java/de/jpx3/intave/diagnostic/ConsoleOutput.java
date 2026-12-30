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

package de.jpx3.intave.diagnostic;

import de.jpx3.intave.IntaveLogger;
import de.jpx3.intave.config.ConfigSection;

import java.util.ArrayList;
import java.util.List;

public final class ConsoleOutput {
  public static boolean FAULT_KICKS = true;
  public static boolean TRUSTFACTOR_DEBUG = true;
  public static boolean CLIENT_VERSION_DEBUG = true;
  public static boolean COMMAND_EXECUTION_DEBUG = true;
  public static final List<String> CONSOLE_OUTPUT = new ArrayList<>();

  public static void applyFrom(ConfigSection section) {
    FAULT_KICKS = loadFrom(section, "fault-kicks", "fault kicks");
    TRUSTFACTOR_DEBUG = loadFrom(section, "trustfactor", "trustfactor changes");
    CLIENT_VERSION_DEBUG = loadFrom(section, "client-version", "client version dumps");
    COMMAND_EXECUTION_DEBUG = loadFrom(section, "command-execution", "command executions");
    printWarnings();
  }

  private static void printWarnings() {
    if (CONSOLE_OUTPUT.isEmpty()) {
      return;
    }
    IntaveLogger.logger().info("Disabled debugs for " + describeListSelection(CONSOLE_OUTPUT));
    CONSOLE_OUTPUT.clear();
  }

  private static String describeListSelection(List<String> elements) {
    int size = elements.size();
    if (size == 0) {
      return "";
    } else if (size == 1) {
      return elements.get(0);
    } else {
      String elementsListed = String.join(", ", elements.subList(0, size - 1));
      String lastElement = elements.get(size - 1);
      return elementsListed + " and " + lastElement;
    }
  }

  private static boolean loadFrom(ConfigSection section, String key, String component) {
    boolean value = section == null || section.getBoolean(key, true);
    if (!value) {
      CONSOLE_OUTPUT.add(component);
    }
    return value;
  }
}

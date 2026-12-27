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

import de.jpx3.intave.annotate.HighOrderService;
import de.jpx3.intave.command.stages.*;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@HighOrderService
public final class CommandForwarder implements CommandExecutor, TabCompleter {
  private final CommandStage rootCommandStage = BaseStage.singletonInstance();

  static {
    BaseStage.singletonInstance();
    InternalsStage.singletonInstance();
    CloudStage.singletonInstance();
    DiagnosticsStage.singletonInstance();
    PerformanceStage.singletonInstance();
    CheckStage.singletonInstance();
  }

  @Override
  public boolean onCommand(CommandSender commandSender, Command command, String s, String[] strings) {
    if (commandSender instanceof BlockCommandSender) {
      return false;
    }
    String rawCommand = String.join(" ", strings).trim();
    rootCommandStage.execute(commandSender, rawCommand);
    return false;
  }

  @Override
  public List<String> onTabComplete(CommandSender commandSender, Command command, String s, String[] arguments) {
    if (arguments.length == 0) {
      return Collections.emptyList();
    }
    String rawCommand = String.join(" ", arguments);
    List<String> tabCompletions = rootCommandStage.tabComplete(commandSender, rawCommand);
    if (tabCompletions == null) {
      return null;
    }
    String prefix = arguments[arguments.length - 1];
    List<String> completions = new ArrayList<>();
    for (String candidate : tabCompletions) {
      if (candidate.regionMatches(true, 0, prefix, 0, prefix.length())) {
        completions.add(candidate);
      }
    }
    return completions;
  }
}

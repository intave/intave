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

package de.jpx3.intave.command.stages;

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.movement.Movement;
import de.jpx3.intave.check.network.Timer;
import de.jpx3.intave.command.CommandStage;
import de.jpx3.intave.command.SubCommand;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;

import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_CHECK_DISABLE;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_CHECK_ENABLE;

public final class CheckStage extends CommandStage {
  private static CheckStage singletonInstance;

  private CheckStage() {
    super(BaseStage.singletonInstance(), "check");
  }

  @SubCommand(
    selectors = "disable",
    usage = "<check-name>",
    description = "Temporarily disable a check",
    permission = COMMAND_CHECK_DISABLE
  )
  public void disableCheck(CommandSender sender, Check check) {
    if (check instanceof Movement || check instanceof Timer) {
      sender.sendMessage(IntavePlugin.prefix() + ChatColor.RED + "The " + check.name() + " check cannot be disabled");
      return;
    }
    if (!IntavePlugin.singletonInstance().checks().setEnabled(check, false)) {
      sender.sendMessage(IntavePlugin.prefix() + check.name() + " is already disabled");
      return;
    }
    sender.sendMessage(IntavePlugin.prefix() + check.name() + " is now " + ChatColor.RED + "disabled");
    sender.sendMessage(IntavePlugin.prefix() + ChatColor.YELLOW + "Warning: This deactivation is not permanent and will be reset when Intave restarts.");
  }

  @SubCommand(
    selectors = "enable",
    usage = "<check-name>",
    description = "Enable a check",
    permission = COMMAND_CHECK_ENABLE
  )
  public void enableCheck(CommandSender sender, Check check) {
    if (!IntavePlugin.singletonInstance().checks().setEnabled(check, true)) {
      sender.sendMessage(IntavePlugin.prefix() + check.name() + " is already enabled");
      return;
    }
    sender.sendMessage(IntavePlugin.prefix() + check.name() + " is now " + ChatColor.GREEN + "enabled");
  }

  public static CheckStage singletonInstance() {
    if (singletonInstance == null) {
      singletonInstance = new CheckStage();
    }
    return singletonInstance;
  }
}

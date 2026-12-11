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
import de.jpx3.intave.command.CommandStage;
import de.jpx3.intave.command.SubCommand;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.storage.LongTermViolationStorage;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.stream.Collectors;

import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_INTERNALS_COLLECTIVEKICK;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_INTERNALS_SENDNOTIFY;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_INTERNALS_STORELOG;

public final class InternalsStage extends CommandStage {
  private static InternalsStage singletonInstance;
  private final IntavePlugin plugin;

  private InternalsStage() {
    super(BaseStage.singletonInstance(), "internals");
    plugin = IntavePlugin.singletonInstance();
  }

  @SubCommand(
    selectors = "sendnotify",
    usage = "<message...>",
    permission = COMMAND_INTERNALS_SENDNOTIFY,
    description = "Send notifications"
  )
  public void internalCommand(CommandSender commandSender, String[] message) {
    String fullMessage = Arrays.stream(message).map(s -> s + " ").collect(Collectors.joining()).trim();
    Modules.violationProcessor().broadcastNotify(fullMessage);
  }

  @SubCommand(
    selectors = "storelog",
    usage = "<player> <check> <vl>",
    permission = COMMAND_INTERNALS_STORELOG,
    description = "Store the log of a player"
  )
  public void storeLog(CommandSender commandSender, Player target, String checkName, Double violationLevel) {
    User user = UserRepository.userOf(target);
    LongTermViolationStorage violationStorage = user.storageOf(LongTermViolationStorage.class);
    violationStorage.noteViolation(checkName, violationLevel.intValue());
    if (LongTermViolationStorage.USE_AUTO_STORAGE) {
      commandSender.sendMessage(IntavePlugin.prefix() + ChatColor.RED + "Auto storage is enabled. This command will not work.");
      return;
    }
    commandSender.sendMessage(IntavePlugin.prefix() + ChatColor.RED +"Added history entry for "+ target.getName() + " " + IntavePlugin.defaultColor() + "reaching " + ChatColor.RED + violationLevel.intValue() + " VL " + IntavePlugin.defaultColor() + "on " + ChatColor.RED + checkName);
  }

  @SubCommand(
    selectors = {"collectivekick", "kickip"},
    usage = "<player> <message>",
    permission = COMMAND_INTERNALS_COLLECTIVEKICK,
    description = "Kicks all players with the same ip as the target player"
  )
  public void collectiveKick(CommandSender commandSender, Player target, String[] messageParts) {
    String message = Arrays.stream(messageParts).map(s -> s + " ").collect(Collectors.joining()).trim();
    for (Player onlinePlayer : Bukkit.getOnlinePlayers()) {
      if (!onlinePlayer.equals(target) && onlinePlayer.getAddress().getAddress().equals(target.getAddress().getAddress())) {
        String parsedMessage = ChatColor.translateAlternateColorCodes('&', message);
        User user = UserRepository.userOf(onlinePlayer);
        Synchronizer.synchronize(user, () -> onlinePlayer.kickPlayer(parsedMessage));
      }
    }
  }

  public static InternalsStage singletonInstance() {
    if (singletonInstance == null) {
      singletonInstance = new InternalsStage();
    }
    return singletonInstance;
  }
}

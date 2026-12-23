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
import de.jpx3.intave.module.violation.MessageFormatter;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.i18n.MessageRecipient;
import de.jpx3.intave.user.storage.LongTermViolationStorage;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.stream.Collectors;

import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_19_4;
import static de.jpx3.intave.user.permission.IntavePermissions.ALERT_SEND;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_INTERNALS_COLLECTIVEKICK;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_INTERNALS_STORELOG;

public final class InternalsStage extends CommandStage {
  private static final String ANIMATION_USAGE = "1 <playername>";
  private static InternalsStage singletonInstance;

  private InternalsStage() {
    super(BaseStage.singletonInstance(), "internals");
  }

  @SubCommand(
    selectors = "animation",
    usage = ANIMATION_USAGE,
    description = "Play a private replay and disconnect the named player"
  )
  public void animation(ConsoleCommandSender console, String[] arguments) {
    MessageRecipient sender = MessageRecipient.of(console);
    if (arguments.length != 2 || !"1".equals(arguments[0])) {
      sender.sendTranslatedMessage("command.usage", commandPath() + "animation ", ANIMATION_USAGE);
      return;
    }
    Player target = Bukkit.getPlayerExact(arguments[1]);
    User user = UserRepository.userOf(target);
    if (!user.hasPlayer() || user.player() != target || !target.isOnline()) {
      sender.sendTranslatedMessage("argument.player", arguments[1]);
      return;
    }
    if (user.protocolVersion() < VER_1_19_4) {
      sender.sendTranslatedMessage("debug.panel.version", "replay");
      return;
    }
    Synchronizer.synchronize(user, () -> {
      if (target.isOnline() && UserRepository.userOf(target) == user) Modules.debugBoxes().playReplay(user);
    });
  }

  @SubCommand(
    selectors = "staffalert",
    usage = "usage.message",
    permission = ALERT_SEND,
    description = "help.staffalert"
  )
  public void staffAlert(CommandSender sender, String[] message) {
    String alert = MessageFormatter.formatStaffAlert(String.join(" ", message));
    IntavePlugin.singletonInstance().cloud().broadcastStaffAlert(alert);
  }

  @SubCommand(
    selectors = "storelog",
    usage = "usage.log",
    permission = COMMAND_INTERNALS_STORELOG,
    description = "help.storelog"
  )
  public void storeLog(MessageRecipient sender, Player target, String checkName, Double violationLevel) {
    User user = UserRepository.userOf(target);
    LongTermViolationStorage violationStorage = user.storageOf(LongTermViolationStorage.class);
    violationStorage.noteViolation(checkName, violationLevel.intValue(), user.joined());
    if (LongTermViolationStorage.USE_AUTO_STORAGE) {
      sender.sendTranslatedMessage("log.automatic");
      return;
    }
    sender.sendTranslatedMessage("log.added", target.getName(), violationLevel.intValue(), checkName);
  }

  @SubCommand(
    selectors = {"collectivekick", "kickip"},
    usage = "usage.kick",
    permission = COMMAND_INTERNALS_COLLECTIVEKICK,
    description = "help.collectivekick"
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

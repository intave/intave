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
import de.jpx3.intave.cloud.Cloud;
import de.jpx3.intave.command.CommandStage;
import de.jpx3.intave.command.SubCommand;
import de.jpx3.intave.user.i18n.MessageRecipient;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.nayoro.Nayoro;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_CLOUD_COMMAND;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_CLOUD_STATUS;

public final class CloudStage extends CommandStage {
  private static CloudStage singletonInstance;

  private CloudStage() {
    super(BaseStage.singletonInstance(), "cloud");
  }

  @SubCommand(
    selectors = "status",
    usage = "",
    description = "help.status",
    permission = COMMAND_CLOUD_STATUS
  )
  public void statusCommand(MessageRecipient sender) {
    Cloud cloud = IntavePlugin.singletonInstance().cloud();
    boolean enabled = cloud.isEnabled();

    if (!enabled) {
      sender.sendTranslatedMessage("cloud.disabled");
      return;
    }

    sender.sendTranslatedMessage("cloud.status");

    // connected to at least one
    boolean connectedToAtLeastOne = cloud.isConnected();
    sender.sendTranslatedMessage(connectedToAtLeastOne ? "cloud.connected" : "cloud.disconnected");
    sender.sendTranslatedMessage("cloud.bytes", formatBytes(cloud.receivedBytes()), formatBytes(cloud.sentBytes()));
  }

  @SubCommand(
    selectors = "command",
    usage = "usage.command",
    description = "help.command",
    permission = COMMAND_CLOUD_COMMAND
  )
  public void commandCommand(User user, String[] commandParts) {
    String command = String.join(" ", commandParts).trim();

    if (command.isEmpty()) {
      user.sendTranslatedMessage("cloud.empty");
      return;
    }

    Cloud cloud = IntavePlugin.singletonInstance().cloud();
    if (!cloud.isEnabled()) {
      user.sendTranslatedMessage("cloud.disabled");
      return;
    }

    if (!cloud.sendCommand(user, command)) {
      user.sendTranslatedMessage("cloud.unavailable");
      return;
    }

    user.sendTranslatedMessage("cloud.sent");
  }

  @SubCommand(
    selectors = "transmission",
    description = "help.transmission",
    permission = COMMAND_CLOUD_STATUS
  )
  public void transmissionCommand(MessageRecipient sender) {
    Cloud cloud = IntavePlugin.singletonInstance().cloud();
    boolean enabled = cloud.isEnabled();

    if (!enabled) {
      sender.sendTranslatedMessage("cloud.disabled");
      return;
    }

    Nayoro nayoro = Modules.nayoro();
    for (Player onlinePlayer : Bukkit.getOnlinePlayers()) {
      User user = UserRepository.userOf(onlinePlayer);
      sender.sendTranslatedMessage("cloud.player", onlinePlayer.getName(),
        sender.translation(nayoro.recordingActiveFor(user) ? "cloud.streaming" : "cloud.idle"),
        sender.translation(nayoro.hasRecordSink(user) ? "cloud.recording" : "cloud.notRecording"));
    }
  }

  private String formatBytes(long bytes) {
    if (bytes < 1024) {
      return bytes + "B";
    } else if (bytes < 1024 * 1024) {
      return bytes / 1024 + "KB";
    } else if (bytes < 1024 * 1024 * 1024) {
      return bytes / (1024 * 1024) + "MB";
    } else {
      return bytes / (1024 * 1024 * 1024) + "GB";
    }
  }

  public static CloudStage singletonInstance() {
    if (singletonInstance == null) {
      singletonInstance = new CloudStage();
    }
    return singletonInstance;
  }
}

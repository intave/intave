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

package de.jpx3.intave.module.filter;

import com.google.common.collect.ImmutableSet;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.contract.mutable.*;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.permission.BukkitPermissionCheck;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static de.jpx3.intave.packet.CancellationPolicy.RECEIVE_CANCELLED;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_19;

public final class CommandFilter extends Filter {
  private static final Set<String> COMMAND_LABELS = ImmutableSet.of("intave", "iac", "intave:intave", "intave:iac");
  private final boolean separateEnable;
  private final boolean disabled;
  private final Map<String, String> redirects = new HashMap<>();

  public CommandFilter(IntavePlugin plugin) {
    super("command", plugin.settings());
    ConfigurationSection settings = plugin.settings();
    separateEnable = settings.getBoolean("command.hide", true);
    disabled = settings.getBoolean("command.fix-tab-kicks", false);
    ConfigurationSection reroute = settings.getConfigurationSection("command.reroute");
    if (reroute != null) {
      reroute.getKeys(false).forEach(key -> redirects.put(key, reroute.getString(key)));
    }
  }

  @OnReceive(cancellationPolicy = RECEIVE_CANCELLED)
  public void receiveChat(User user, MutableChatPacket packet) {
    if (user.protocolVersion() >= VER_1_19) return;
    setTextIfChanged(packet, rewriteCommand(user.player(), packet.text()));
  }

  @OnReceive(cancellationPolicy = RECEIVE_CANCELLED)
  public void receiveCommand(User user, MutableChatCommandPacket packet) {
    if (packet.hasSignedArguments()) return;
    rewriteSlashlessCommand(user.player(), packet);
  }

  @OnReceive(cancellationPolicy = RECEIVE_CANCELLED)
  public void receiveCompletionRequest(User user, MutableTabCompleteRequestPacket packet) {
    if (packet.assumeCommand() && !packet.text().startsWith("/")) {
      rewriteSlashlessCommand(user.player(), packet);
    } else {
      setTextIfChanged(packet, rewriteCommand(user.player(), packet.text()));
    }
  }

  private void rewriteSlashlessCommand(Player player, MutableTextual packet) {
    String command = rewriteCommand(player, "/" + packet.text());
    setTextIfChanged(packet, command.startsWith("/") ? command.substring(1) : command);
  }

  private void setTextIfChanged(MutableTextual packet, String text) {
    if (!packet.text().equals(text)) packet.setText(text);
  }

  private String rewriteCommand(Player player, String original) {
    String replacement = original;
    String command = original.trim().toLowerCase(Locale.ROOT);
    for (Map.Entry<String, String> entry : redirects.entrySet()) {
      if (command.startsWith(entry.getKey()) && !entry.getValue().toLowerCase(Locale.ROOT).contains("root")) {
        replacement = entry.getValue() + command.substring(entry.getKey().length());
        command = replacement.trim().toLowerCase(Locale.ROOT);
      }
    }
    if ((command.startsWith("/iac") || command.startsWith("/intave")) && !permitted(player)) {
      replacement = "/intavecommandforward";
    }
    return replacement;
  }

  @OnSend(cancellationPolicy = RECEIVE_CANCELLED)
  public void sendCompletions(Player player, MutableTabCompleteResponsePacket packet) {
    if (permitted(player)) return;
    // ViaVersion can replace the command name from the start of the input or just after '/'.
    int start = packet.replacementStart();
    boolean root = start == 0 || start == 1;
    packet.removeSuggestionsIf(s -> s.contains("/intave") || s.contains("/iac")
      || root && COMMAND_LABELS.contains(s));
  }

  private static boolean permitted(Player player) {
    return BukkitPermissionCheck.permissionCheck(player, "intave.command");
  }

  @Override
  protected boolean enabled() {
    return (super.enabled() || separateEnable) && !disabled;
  }
}

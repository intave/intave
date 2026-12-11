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

package de.jpx3.intave.check.network.filter;

import com.google.common.base.Supplier;
import com.google.common.base.Suppliers;
import com.google.common.collect.ImmutableSet;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.check.CheckPart;
import de.jpx3.intave.check.network.Filter;
import de.jpx3.intave.command.stages.BaseStage;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.contract.mutable.*;
import de.jpx3.intave.user.User;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static de.jpx3.intave.packet.CancellationPolicy.RECEIVE_CANCELLED;
import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_19;

public final class CommandFilter extends CheckPart<Filter> {
  private static final Set<String> COMMAND_LABELS = ImmutableSet.of("intave", "iac", "intave:intave", "intave:iac");
  private final Map<String, String> redirects = new HashMap<>();

  public CommandFilter(Filter parent, @Nullable ConfigurationSection reroute) {
    super(parent);
    if (reroute != null) {
      reroute.getKeys(false).forEach(key -> redirects.put(key, reroute.getString(key)));
    }
  }

  @OnReceive(cancellationPolicy = RECEIVE_CANCELLED)
  public void receiveChat(User user, MutableChatInPacket packet) {
    if (user.protocolVersion() >= VER_1_19) return;
    setTextIfChanged(packet, rewriteCommand(user.player(), packet.text()));
  }

  @OnReceive(cancellationPolicy = RECEIVE_CANCELLED)
  public void receiveCommand(User user, MutableChatCommand packet) {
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
    int firstSpace = command.indexOf(' ');
    String label = firstSpace < 0 ? command : command.substring(0, firstSpace);
    if (label.startsWith("/") && COMMAND_LABELS.contains(label.substring(1)) && !permitted(player)) {
      replacement = "/intavecommandforward";
    }
    return replacement;
  }

  @OnSend(cancellationPolicy = RECEIVE_CANCELLED)
  public void sendCompletions(Player player, MutableTabCompleteResponsePacket packet) {
    // ViaVersion can replace the command name from the start of the input or just after '/'.
    int start = packet.replacementStart();
    boolean root = start == 0 || start == 1;
    Supplier<Boolean> visible = Suppliers.memoize(() -> permitted(player));
    packet.removeSuggestionsIf(s -> (s.contains("/intave") || s.contains("/iac")
      || root && COMMAND_LABELS.contains(s)) && !visible.get());
  }

  private static boolean permitted(Player player) {
    return BaseStage.singletonInstance().hasAccessibleCommand(player);
  }
}

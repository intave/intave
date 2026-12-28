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

import ac.intave.cloud.protocol.packets.player.ClientboundPlayerInfoSuggestions;
import ac.intave.cloud.protocol.packets.player.ServerboundPlayerInfoRequest;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.executor.task.Tasks;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.immutable.TabCompleteRequestPacket;
import de.jpx3.intave.packet.wire.tabcomplete.TabCompleteResponseWirePacket;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.user.User;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static de.jpx3.intave.packet.CancellationPolicy.DONT_RECEIVE_CANCELLED;
import static de.jpx3.intave.packet.ListenerPriority.LAST;
import static de.jpx3.intave.user.permission.IntavePermissions.COMMAND_INFO;

/** Answer the original Minecraft transaction asynchronously, after command aliases have been expanded. */
public final class PlayerInfoCompletion extends Module {
  private static final Pattern COMMAND = Pattern.compile("([^ ]+) info ([^ ]+)", Pattern.CASE_INSENSITIVE);
  private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();
  private boolean disabled;

  @Override
  public void enable() {
    disabled = plugin.settings().getBoolean("command.fix-tab-kicks");
  }

  @OnReceive(priority = LAST, cancellationPolicy = DONT_RECEIVE_CANCELLED)
  public void receive(User viewer, Cancellable cancellation, TabCompleteRequestPacket packet) {
    if (disabled || viewer == null || !viewer.hasPlayer()) return;
    pending.remove(viewer.id());
    String prefix = prefix(packet.text(), packet.assumeCommand());
    if (prefix == null || !viewer.player().hasPermission(COMMAND_INFO) || !plugin.cloud().canSuggestPlayerInfo(viewer)) return;
    Pending request = new Pending(packet.transactionId(), packet.text().length() - prefix.length(), prefix);
    pending.put(viewer.id(), request);
    cancellation.setCancelled(true);

    // Typing another character before the delay expires supersedes this lookup.
    Tasks.delayedNamed("Info prefix", () -> {
      if (pending.get(viewer.id()) != request) return;
      if (!viewer.hasPlayer() || !viewer.player().hasPermission(COMMAND_INFO)) {
        pending.remove(viewer.id(), request);
        return;
      }
      plugin.cloud().suggestPlayerInfo(viewer, request.id, prefix);
      Tasks.delayedNamed("Info timeout", () -> reply(viewer, request, Collections.emptyList()), 30).startUserSync(viewer);
    }, 2).startUserSync(viewer);
  }

  static String prefix(String text, boolean assumeCommand) {
    if (!assumeCommand && !text.startsWith("/")) return null;
    Matcher match = COMMAND.matcher(text);
    if (!match.matches() || !IntavePlugin.command().matches(match.group(1))) {
      return null;
    }
    String prefix = match.group(2);
    return prefix.length() >= ServerboundPlayerInfoRequest.MIN_PREFIX && ServerboundPlayerInfoRequest.validName(prefix) ? prefix : null;
  }

  public void complete(User viewer, ClientboundPlayerInfoSuggestions packet) {
    Pending request = pending.get(viewer.id());
    if (request == null || !request.id.equals(packet.requestUuid())) return;
    Synchronizer.synchronize(viewer, () -> reply(viewer, request, packet.names()));
  }

  private void reply(User viewer, Pending request, List<String> names) {
    if (!pending.remove(viewer.id(), request) || !viewer.hasPlayer() || !viewer.player().isOnline()
      || !viewer.player().hasPermission(COMMAND_INFO)) return;
    PacketSender.send(viewer, TabCompleteResponseWirePacket.reply(viewer.protocolVersion(), request.transaction,
      request.start, request.prefix.length(), request.filter(names)));
  }

  @BukkitEventSubscription
  public void quit(PlayerQuitEvent event) {
    pending.remove(event.getPlayer().getUniqueId());
  }

  @Override
  public void disable() {
    pending.clear();
  }

  static final class Pending {
    final UUID id = UUID.randomUUID();
    final int transaction, start;
    final String prefix;

    Pending(int transaction, int start, String prefix) {
      this.transaction = transaction;
      this.start = start;
      this.prefix = prefix;
    }

    List<String> filter(List<String> names) {
      return names.stream()
        .filter(ServerboundPlayerInfoRequest::validName)
        .filter(name -> name.regionMatches(true, 0, prefix, 0, prefix.length()))
        .limit(ServerboundPlayerInfoRequest.MAX_RESULTS)
        .collect(Collectors.toList());
    }
  }
}

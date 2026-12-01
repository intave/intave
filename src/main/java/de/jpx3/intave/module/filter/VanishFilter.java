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

import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.contract.immutable.PlayerInfoPacket;
import de.jpx3.intave.packet.contract.immutable.PlayerInfoRemovePacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerInfoPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerInfoRemovePacket;
import de.jpx3.intave.packet.contract.mutable.MutableTabCompleteResponsePacket;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.ProtocolMetadata;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;

import java.util.*;

import static de.jpx3.intave.packet.CancellationPolicy.RECEIVE_CANCELLED;
import static de.jpx3.intave.packet.ListenerPriority.LAST;
import static de.jpx3.intave.share.PlayerInfoAction.*;

public final class VanishFilter extends Filter {
  private final boolean disabled;

  public VanishFilter(IntavePlugin plugin) {
    super("vanish", plugin.settings());
    disabled = plugin.settings().getBoolean("command.fix-tab-kicks", false);
  }

  @OnSend(cancellationPolicy = RECEIVE_CANCELLED)
  public void filterPlayerInfo(User user, Cancellable cancellation, MutablePlayerInfoPacket packet) {
    if (packet.actions().isEmpty()) return;
    List<UUID> original = packet.playerIds();
    List<UUID> visible = new ArrayList<>(original);
    if (!packet.hasAction(ADD_PLAYER) && (packet.hasAction(UPDATE_GAME_MODE)
        || packet.hasAction(UPDATE_LATENCY) || packet.hasAction(REMOVE_PLAYER))) {
      ProtocolMetadata protocol = user.meta().protocol();
      synchronized (protocol) {
        visible.retainAll(protocol.shownPlayers);
      }
    }
    if (visible.isEmpty()) {
      cancellation.setCancelled(true);
      return;
    }
    Collections.shuffle(visible);
    if (!original.equals(visible)) packet.setPlayerIds(visible);
  }

  @OnSend
  public void trackPlayerInfo(User user, PlayerInfoPacket packet) {
    ProtocolMetadata protocol = user.meta().protocol();
    synchronized (protocol) {
      if (packet.hasAction(ADD_PLAYER)) protocol.shownPlayers.addAll(packet.playerIds());
      if (packet.hasAction(REMOVE_PLAYER)) protocol.shownPlayers.removeAll(packet.playerIds());
    }
  }

  @OnSend(cancellationPolicy = RECEIVE_CANCELLED)
  public void filterRemoval(User user, MutablePlayerInfoRemovePacket packet) {
    ProtocolMetadata protocol = user.meta().protocol();
    List<UUID> visible = new ArrayList<>(packet.playerIds());
    synchronized (protocol) {
      if (visible.retainAll(protocol.shownPlayers)) packet.setPlayerIds(visible);
    }
  }

  @OnSend
  public void trackRemoval(User user, PlayerInfoRemovePacket packet) {
    ProtocolMetadata protocol = user.meta().protocol();
    synchronized (protocol) {
      protocol.shownPlayers.removeAll(packet.playerIds());
    }
  }

  @OnSend(priority = LAST, cancellationPolicy = RECEIVE_CANCELLED)
  public void sendCompletions(User user, MutableTabCompleteResponsePacket packet) {
    ProtocolMetadata protocol = user.meta().protocol();
    Set<String> hidden = new HashSet<>();
    synchronized (protocol) {
      for (Player player : Bukkit.getOnlinePlayers()) {
        if (!protocol.shownPlayers.contains(player.getUniqueId())) hidden.add(player.getName());
      }
    }
    packet.removeSuggestionsIf(hidden::contains);
  }

  @Override
  protected boolean enabled() {
    return !disabled && super.enabled();
  }
}

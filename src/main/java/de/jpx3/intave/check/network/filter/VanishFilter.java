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

import de.jpx3.intave.check.CheckPart;
import de.jpx3.intave.check.network.Filter;
import de.jpx3.intave.module.linker.packetperfect.OnSend;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerInfoPacket;
import de.jpx3.intave.packet.contract.mutable.MutablePlayerInfoRemovePacket;
import de.jpx3.intave.packet.contract.mutable.MutableTabCompleteResponsePacket;
import de.jpx3.intave.share.Cancellable;
import de.jpx3.intave.user.User;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.*;

import static de.jpx3.intave.packet.CancellationPolicy.RECEIVE_CANCELLED;
import static de.jpx3.intave.packet.ListenerPriority.LAST;
import static de.jpx3.intave.share.PlayerInfoAction.*;

public final class VanishFilter extends CheckPart<Filter> {
  public VanishFilter(Filter parent) {
    super(parent);
  }

  @OnSend(cancellationPolicy = RECEIVE_CANCELLED)
  public void filterPlayerInfo(User user, Cancellable cancellation, MutablePlayerInfoPacket packet) {
    if (packet.actions().isEmpty()) return;
    List<UUID> original = packet.playerIds();
    List<UUID> visible = new ArrayList<>(original);
    if (!packet.hasAction(ADD_PLAYER) && (packet.hasAction(UPDATE_GAME_MODE)
        || packet.hasAction(UPDATE_LATENCY) || packet.hasAction(REMOVE_PLAYER))) {
      visible.retainAll(user.meta().connection().playerProfileNames.keySet());
    }
    if (visible.isEmpty()) {
      cancellation.setCancelled(true);
      return;
    }
    Collections.shuffle(visible);
    if (!original.equals(visible)) packet.setPlayerIds(visible);
  }

  @OnSend(cancellationPolicy = RECEIVE_CANCELLED)
  public void filterRemoval(User user, MutablePlayerInfoRemovePacket packet) {
    List<UUID> visible = new ArrayList<>(packet.playerIds());
    if (visible.retainAll(user.meta().connection().playerProfileNames.keySet())) packet.setPlayerIds(visible);
  }

  @OnSend(priority = LAST, cancellationPolicy = RECEIVE_CANCELLED)
  public void sendCompletions(User user, MutableTabCompleteResponsePacket packet) {
    Map<UUID, String> visible = user.meta().connection().playerProfileNames;
    boolean namesOnly = user.meta().protocol().isPreMinecraft8();
    Set<String> hidden = new HashSet<>();
    for (Player player : Bukkit.getOnlinePlayers()) {
      boolean listed = namesOnly ? visible.containsValue(player.getName()) : visible.containsKey(player.getUniqueId());
      if (!listed) hidden.add(player.getName());
    }
    packet.removeSuggestionsIf(hidden::contains);
  }
}

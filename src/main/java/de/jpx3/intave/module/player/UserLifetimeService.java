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

package de.jpx3.intave.module.player;

import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.reflect.PlayerChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import io.netty.channel.Channel;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public final class UserLifetimeService extends Module {
  @Override
  public void enable() {
    for (Player player : Bukkit.getOnlinePlayers()) {
      UserRepository.registerUser(player);
      User user = UserRepository.userOf(player);
      user.meta().connection().playerWorldId = player.getWorld().getUID();
      user.delayedSetup();
    }
  }

  @BukkitEventSubscription(priority = EventPriority.LOWEST)
  public void receiveJoin(PlayerJoinEvent event) {
    Player player = event.getPlayer();
    User user = UserRepository.userOf(player);
    if (!user.hasPlayer() || user.player() != player) {
      Channel channel = PlayerChannel.findChannel(player);
      if (channel == null || !channel.isActive()) {
        return;
      }
      Binding binding;
      try {
        binding = Binding.of(channel);
      } catch (IllegalStateException noBinding) {
        if (!channel.isActive()) {
          return;
        }
        throw noBinding;
      }
      user = UserRepository.registerJoiningUser(player, binding);
    }
    user.meta().connection().playerWorldId = player.getWorld().getUID();
  }

  @BukkitEventSubscription(priority = EventPriority.LOWEST)
  public void receiveWorldChange(PlayerChangedWorldEvent event) {
    Player player = event.getPlayer();
    User user = UserRepository.userOf(player);
    if (user.hasPlayer() && user.player() == player) {
      user.meta().connection().playerWorldId = player.getWorld().getUID();
    }
  }

  @BukkitEventSubscription(priority = EventPriority.HIGHEST)
  public void receiveQuit(PlayerQuitEvent event) {
    UserRepository.unregisterUser(event.getPlayer());
  }
}

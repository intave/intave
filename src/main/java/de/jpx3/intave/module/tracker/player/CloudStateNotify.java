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

package de.jpx3.intave.module.tracker.player;

import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.player.PlayerKick;
import de.jpx3.intave.user.i18n.Language;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public final class CloudStateNotify extends Module {
  @BukkitEventSubscription(priority = EventPriority.HIGHEST)
  public void on(AsyncPlayerPreLoginEvent login) {
    if (login.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED || login.getUniqueId() == null) {
      return;
    }
    long expires = plugin.cloud().checkLogin(login.getUniqueId(), login.getName(), login.getAddress());
    if (expires > 0) {
      Language language = plugin.cloud().loginLanguage(login.getUniqueId());
      login.disallow(AsyncPlayerPreLoginEvent.Result.KICK_BANNED,
        PlayerKick.banMessage(language, login.getName(), login.getUniqueId(), expires).toLegacyText());
    }
  }

  @BukkitEventSubscription
  public void on(PlayerJoinEvent join) {
    plugin.cloud().playerLogin(join.getPlayer());
  }

  @BukkitEventSubscription
  public void on(PlayerKickEvent kick) {
    if (!kick.isCancelled()) {
      plugin.cloud().playerKicked(kick.getPlayer(), kick.getReason());
    }
  }

  @BukkitEventSubscription(priority = EventPriority.HIGHEST)
  public void on(PlayerQuitEvent quit) {
    plugin.cloud().playerLogout(quit.getPlayer());
  }
}

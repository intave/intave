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

package de.jpx3.intave.module.tracker.entity;

import de.jpx3.intave.executor.ShutdownTasks;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.user.UserRepository;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.plugin.Plugin;

import java.util.Map;

public final class EntityIdTranslationStorage extends Module {
  private static final String RELOAD_METADATA_KEY = "intave::DT6NyhqI5bPJTeQRO6KWl1hNcEy2YZAp";

  @Override
  public void enable() {
    ShutdownTasks.addBeforeAll(this::saveTranslations);
    for (Player player : Bukkit.getOnlinePlayers()) {
      Plugin owningPlugin = null;
      for (MetadataValue metadata : player.getMetadata(RELOAD_METADATA_KEY)) {
        Map<Integer, Integer> translations = (Map<Integer, Integer>) metadata.value();
        if (translations != null && metadata.getOwningPlugin().getName().equalsIgnoreCase("Intave")) {
          UserRepository.userOf(player).meta().connection().insertIdTranslations(translations);
          owningPlugin = metadata.getOwningPlugin();
          break;
        }
      }
      if (owningPlugin != null) {
        player.removeMetadata(RELOAD_METADATA_KEY, owningPlugin);
      }
    }
  }

  private void saveTranslations() {
    for (Player player : Bukkit.getOnlinePlayers()) {
      Map<Integer, Integer> translation = UserRepository.userOf(player).meta().connection().globalEntityIdsToLocalIds();
      player.removeMetadata(RELOAD_METADATA_KEY, plugin);
      player.setMetadata(RELOAD_METADATA_KEY, new FixedMetadataValue(plugin, translation));
    }
  }
}

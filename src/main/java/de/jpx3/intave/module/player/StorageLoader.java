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

import de.jpx3.intave.access.player.storage.EmptyStorageGateway;
import de.jpx3.intave.access.player.storage.StorageGateway;
import de.jpx3.intave.cloud.request.CloudStorageGateaway;
import de.jpx3.intave.executor.BackgroundExecutors;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.executor.task.Task;
import de.jpx3.intave.executor.task.Tasks;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.linker.bukkit.BukkitEventSubscription;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.storage.PlayerStorage;
import de.jpx3.intave.user.storage.PlaytimeStorage;
import de.jpx3.intave.user.storage.Storage;
import de.jpx3.intave.user.storage.Storages;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.nio.ByteBuffer;
import java.util.UUID;
import java.util.function.Consumer;

import static java.util.concurrent.TimeUnit.MINUTES;

public final class StorageLoader extends Module {
  private volatile StorageGateway storageGateway = new EmptyStorageGateway();
  private static final long AUTO_REFRESH = MINUTES.toMillis(20);
  private Task refreshTask;

  @Override
  public void enable() {
    Bukkit.getOnlinePlayers().forEach(this::requestStorageFor);
    refreshTask = Tasks.periodicNamed(
      "StorageLoader.autoRefresh",
      () -> UserRepository.applyOnOnlineUsers(this::saveStorageFor),
      AUTO_REFRESH / 50,
      AUTO_REFRESH / 50
    ).startAsync();
  }

  @Override
  public void disable() {
    if (refreshTask != null) {
      refreshTask.cancel();
      refreshTask = null;
    }
    UserRepository.applyOnOnlineUsers(this::saveStorageFor);
  }

  @BukkitEventSubscription(priority = EventPriority.HIGHEST)
  public void on(PlayerJoinEvent join) {
    requestStorageFor(join.getPlayer());
  }

  @BukkitEventSubscription(priority = EventPriority.HIGH)
  public void on(PlayerQuitEvent quit) {
    saveStorageFor(quit.getPlayer());
  }

  public void nullableManualStorageRequest(UUID id, Consumer<? super PlayerStorage> storage) {
    BackgroundExecutors.execute(() ->
      storageGateway.requestStorage(id, byteBuffer -> {
        if (byteBuffer.array().length == 0) {
          storage.accept(null);
          return;
        }
        PlayerStorage playerStorage = Storages.emptyPlayerStorageFor(id);
        StorageIOProcessor.inputTo(playerStorage, byteBuffer);
        storage.accept(playerStorage);
      })
    );
  }

  public void requestStorageFor(Player player) {
    User user = UserRepository.userOf(player);
    if (!user.hasPlayer()) {
      return;
    }
    Storage storage = user.mainStorage();
    UUID id = player.getUniqueId();
    StorageGateway gateway = storageGateway;
    Consumer<ByteBuffer> load = buffer -> {
      if (gateway instanceof CloudStorageGateaway && (gateway != storageGateway || user.storageLoaded())) {
        return;
      }
      StorageIOProcessor.inputTo(storage, buffer);
      checkDebugTag(player, storage);
      user.notifyStorageLoadSubscribers();
    };
    if (gateway instanceof CloudStorageGateaway) {
      gateway.requestStorage(id, load);
    } else {
      BackgroundExecutors.execute(() -> gateway.requestStorage(id, load));
    }
  }

  private void checkDebugTag(Player player, Storage storage) {
    if (storage instanceof PlayerStorage) {
      PlayerStorage playerStorage = (PlayerStorage) storage;
      PlaytimeStorage playtimeStorage = playerStorage.storageOf(PlaytimeStorage.class);
      if (playtimeStorage != null) {
        if (playtimeStorage.readTag() != 0) {
          recurringLevelSet(player, 20, playtimeStorage.readTag());
        }
      }
    }
  }

  private void recurringLevelSet(Player player, int tick, int level) {
    User user = UserRepository.userOf(player);
    Synchronizer.synchronizeDelayed(user, () -> {
      user.sendExperienceLevel(tick > 0 ? level : player.getLevel());
      if (tick > 0) {
        recurringLevelSet(player, tick - 1, level);
      }
    }, 5);
  }

  public void saveStorageFor(Player player) {
    User user = UserRepository.userOf(player);
    saveStorageFor(user);
  }

  private void saveStorageFor(User user) {
    Storage storage = user.mainStorage();
    if (!user.hasPlayer()) {
      return;
    }
    Player player = user.player();
    UUID id = player.getUniqueId();
    ByteBuffer buffer = StorageIOProcessor.outputFrom(storage);
    if (buffer.array().length > 40_000) {
      return;
    }
    StorageGateway gateway = storageGateway;
    if (gateway instanceof CloudStorageGateaway) {
      // Enqueue the write before CloudStateNotify releases the player's ID on quit.
      gateway.saveStorage(id, buffer);
    } else {
      BackgroundExecutors.execute(() -> gateway.saveStorage(id, buffer));
    }
  }

  public boolean hasStorageGateway() {
    return storageGateway != null && !(storageGateway instanceof EmptyStorageGateway);
  }

  public StorageGateway storageGateway() {
    return storageGateway;
  }

  public void setStorageGateway(StorageGateway storageGateway) {
    if (storageGateway == null) {
      storageGateway = new EmptyStorageGateway();
    }
    this.storageGateway = storageGateway;
  }
}

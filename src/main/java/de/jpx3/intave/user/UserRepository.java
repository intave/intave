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

package de.jpx3.intave.user;

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.executor.ShutdownTasks;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.module.mitigate.HurttimeModifier;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.share.opt.CopyOnWriteHashMap;
import de.jpx3.intave.version.MinecraftVersions;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Consumer;

public final class UserRepository {
  private static final CopyOnWriteHashMap<UUID, User> repository = new CopyOnWriteHashMap<>();
  private static final ConcurrentMap<Integer, User> usersByEntityId = new ConcurrentHashMap<>();
  private static final User fallbackUser = UserFactory.createFallback();

  // used to load the class on startup
  public static void setup() {
    ShutdownTasks.add(UserRepository::die);
  }

  public static void registerUser(Player player) {
    registerUser(player, false);
  }

  public static User registerJoiningUser(Player player) {
    return registerUser(player, true);
  }

  public static User registerJoiningUser(Player player, Binding binding) {
    return registerUser(player, binding, true);
  }

  private static synchronized User registerUser(Player player, boolean scheduleDelayedSetup) {
    return registerUser(player, null, scheduleDelayedSetup);
  }

  private static synchronized User registerUser(Player player, @Nullable Binding binding, boolean scheduleDelayedSetup) {
    UUID id = player.getUniqueId();
    User existing = repository.get(id);
    if (existing != null) {
      if (existing.player() == player) {
        return existing;
      }
      unregisterUser(existing.player());
    }
    User user = binding != null ? UserFactory.createUserFor(player, binding) : UserFactory.createUserFor(player);
    manuallyRegisterUser(player, user);
    if (IntaveControl.RESET_HURT_TIME_ON_JOIN) {
      Synchronizer.synchronizeDelayed(user, () -> {
        HurttimeModifier.setNoDamageTicksOf(player, 20);
      }, 20);
    }
    if (IntaveControl.GIVE_RIPTIDE_V_TRIDENT_ON_JOIN && MinecraftVersions.VER1_14_0.atOrAbove()) {
      Synchronizer.synchronizeDelayed(user, () -> {
        if (!player.getInventory().contains(Material.getMaterial("TRIDENT"))) {
          ItemStack trident = new ItemStack(Material.getMaterial("TRIDENT"));
          trident.addUnsafeEnchantment(Enchantment.getByName("RIPTIDE"), 5);
          player.getInventory().addItem(trident);
        }
      }, 20);
    }
    if (scheduleDelayedSetup) {
      Synchronizer.synchronizeDelayed(user, () -> {
        if (repository.get(id) == user) {
          user.delayedSetup();
        }
      }, 20);
    }
    return user;
  }

  public static synchronized void manuallyRegisterUser(Player player, User user) {
    int entityId = player.getEntityId();
    User previous = repository.put(player.getUniqueId(), user);
    if (previous != null && previous != user) {
      usersByEntityId.remove(previous.entityId(), previous);
    }
    usersByEntityId.put(entityId, user);
  }

  /** Resolves a packet's entity ID within the viewer's world without accessing Bukkit on the packet thread. */
  public static @Nullable User findByEntityId(User viewer, int entityId) {
    User user = usersByEntityId.get(entityId);
    if (user == null) {
      return null;
    }
    UUID worldId = viewer.meta().connection().playerWorldId;
    return worldId != null && worldId.equals(user.meta().connection().playerWorldId) ? user : null;
  }

  public static boolean hasUser(Player player) {
    return repository.containsKey(player.getUniqueId());
  }

  public static synchronized void unregisterUser(Player player) {
    UUID id = player.getUniqueId();
    User user = repository.get(id);
    if (user != null && user.player() == player) {
      user.unregister();
      usersByEntityId.remove(player.getEntityId(), user);
      repository.remove(id);
    }
  }

  public static @NotNull User userOf(@Nullable Player player) {
    if (player == null) {
      return fallbackUser;
    }
    User user = repository.get(player.getUniqueId());
    return user != null ? user : fallbackUser;
  }

  public static @NotNull User userOf(@Nullable UUID uuid) {
    if (uuid == null) {
      return fallbackUser;
    }
    User user = repository.get(uuid);
    return user != null ? user : fallbackUser;
  }

  public static void applyOnAll(Consumer<? super User> consumer) {
    repository.forEachValue(consumer);
  }

  public static List<User> snapshot() {
    List<User> users = new ArrayList<>();
    applyOnAll(users::add);
    return users;
  }

  public static void applyOnOnlineUsers(Consumer<? super User> consumer) {
    for (Player player : Bukkit.getOnlinePlayers()) {
      User user = repository.get(player.getUniqueId());
      if (user != null) {
        consumer.accept(user);
      }
    }
  }

  public static synchronized void die() {
    unregisterAll();
    repository.clear();
    usersByEntityId.clear();
  }

  private static void unregisterAll() {
    repository.forEachKey(uuid -> {
      Player player = Bukkit.getPlayer(uuid);
      if (player != null) {
        unregisterUser(player);
      }
    });
  }

	public static User fallback() {
    return fallbackUser;
	}
}

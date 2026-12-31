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

import de.jpx3.intave.module.linker.bukkit.OneBukkitEventForOne;
import de.jpx3.intave.user.storage.PlayerStorage;
import de.jpx3.intave.user.storage.PlaytimeStorage;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockPlaceEvent;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class UserRepositoryTest {

  @Test
  void fallbackContextsAndStorageAreReusedOnlyWithinTheirUser() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    User fallback = UserRepository.fallback();
    User other = UserFactory.createFallback();
    assertSame(fallback, UserRepository.userOf((Player) null));
    assertSame(fallback.userContext(), fallback.userContext());
    assertSame(fallback.playerContext(), fallback.playerContext());
    assertNotSame(fallback.userContext(), other.userContext());
    assertTrue(fallback.userContext().replacements().isEmpty());

    PlaytimeStorage playtime = fallback.storageOf(PlaytimeStorage.class);
    PlayerStorage storage = assertInstanceOf(PlayerStorage.class, fallback.mainStorage());
    assertNotNull(playtime);
    assertSame(storage, fallback.mainStorage());
    assertSame(playtime, storage.storageOf(PlaytimeStorage.class));
    assertNotSame(playtime, other.storageOf(PlaytimeStorage.class));
  }

  @Test
  void perPlayerBlockPlacementOnlyReachesThePlacingUser() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    Player placer = player(UUID.randomUUID());
    Player other = player(UUID.randomUUID());
    User owner = user(placer, new AtomicInteger());
    UserRepository.manuallyRegisterUser(placer, owner);
    UserRepository.manuallyRegisterUser(other, user(other, new AtomicInteger()));
    try {
      var listeners = new OneBukkitEventForOne<User, User>(user -> user);
      var visited = new ArrayList<User>();
      listeners.apply(new BlockPlaceEvent(null, null, null, null, placer, true), visited::add);
      assertEquals(1, visited.size());
      assertSame(owner, visited.get(0));
      visited.clear();
      Player unknown = player(UUID.randomUUID());
      listeners.apply(new BlockPlaceEvent(null, null, null, null, unknown, true), visited::add);
      assertTrue(visited.isEmpty());
    } finally {
      UserRepository.unregisterUser(other);
      UserRepository.unregisterUser(placer);
    }
  }

  @Test
  void resolvesAndRemovesUsersThroughAnEqualUuidInstance() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    UUID storedId = UUID.randomUUID();
    UUID equalId = new UUID(storedId.getMostSignificantBits(), storedId.getLeastSignificantBits());
    AtomicInteger unregisterCalls = new AtomicInteger();
    Player player = player(storedId);
    User user = user(player, unregisterCalls);

    UserRepository.manuallyRegisterUser(player, user);
    try {
      assertSame(user, UserRepository.userOf(equalId));
      assertTrue(UserRepository.hasUser(player));
      AtomicReference<User> visited = new AtomicReference<>();
      UserRepository.applyOnAll(candidate -> {
        if (candidate == user) {
          visited.set(candidate);
        }
      });
      assertSame(user, visited.get());
    } finally {
      UserRepository.unregisterUser(player);
    }

    assertFalse(UserRepository.hasUser(player));
    assertSame(UserRepository.fallback(), UserRepository.userOf(equalId));
    assertEquals(1, unregisterCalls.get());
  }

  @Test
  void loginAndJoinReuseTheSameUserAndAnOldQuitCannotRemoveIt() {
    MinecraftVersion.setCurrent(MinecraftVersions.VER26_3);
    UUID id = UUID.randomUUID();
    Player previousSession = player(id);
    Player currentSession = player(id);
    AtomicInteger unregisterCalls = new AtomicInteger();
    User currentUser = user(currentSession, unregisterCalls);
    UserRepository.manuallyRegisterUser(currentSession, currentUser);
    try {
      assertSame(currentUser, UserRepository.registerJoiningUser(currentSession));
      UserRepository.unregisterUser(previousSession);
      assertSame(currentUser, UserRepository.registerJoiningUser(currentSession));
      assertEquals(0, unregisterCalls.get());
    } finally {
      UserRepository.unregisterUser(currentSession);
    }
    assertEquals(1, unregisterCalls.get());
  }

  private static Player player(UUID id) {
    return (Player) Proxy.newProxyInstance(
      Player.class.getClassLoader(),
      new Class<?>[]{Player.class},
      (proxy, method, arguments) -> switch (method.getName()) {
        case "getUniqueId" -> id;
        case "getEntityId" -> id.hashCode();
        default -> null;
      }
    );
  }

  private static User user(Player player, AtomicInteger unregisterCalls) {
    return (User) Proxy.newProxyInstance(
      User.class.getClassLoader(),
      new Class<?>[]{User.class},
      (proxy, method, arguments) -> {
        if (method.getName().equals("player")) {
          return player;
        }
        if (method.getName().equals("unregister")) {
          unregisterCalls.incrementAndGet();
        }
        return null;
      }
    );
  }
}

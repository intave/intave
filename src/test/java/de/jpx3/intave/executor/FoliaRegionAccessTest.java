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

package de.jpx3.intave.executor;

import de.jpx3.intave.executor.task.Tasks;
import de.jpx3.intave.module.dispatch.DesyncWatchdog;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.user.User;
import net.bytebuddy.ByteBuddy;
import net.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.bytebuddy.implementation.FixedValue;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static java.lang.reflect.Modifier.PUBLIC;
import static java.lang.reflect.Modifier.STATIC;
import static org.junit.jupiter.api.Assertions.*;

class FoliaRegionAccessTest {
  // The test runtime uses Spigot. Isolate the Folia platform methods so the rest
  // of the suite still sees the original Bukkit and Tasks classes.
  @Test
  void watchdogWaitsForTeleportCompletionWithoutCallingSynchronousTeleport() throws Exception {
    CompletableFuture<Boolean> result = new CompletableFuture<>();
    var tasks = new ByteBuddy().subclass(Object.class).name(Tasks.class.getName())
      .defineMethod("teleportOnEntityRegion", CompletableFuture.class, PUBLIC | STATIC)
      .withParameters(Entity.class, Location.class).intercept(FixedValue.reference(result)).make();
    Class<?> watchdog = new ByteBuddy().redefine(DesyncWatchdog.class).make().include(tasks)
      .load(getClass().getClassLoader(), ClassLoadingStrategy.Default.CHILD_FIRST).getLoaded();
    var teleport = watchdog.getDeclaredMethod("teleport", User.class, Location.class, PacketLogging.class);
    teleport.setAccessible(true);
    AtomicInteger synchronous = new AtomicInteger();
    Player player = (Player) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Player.class},
      (proxy, method, args) -> {
        if (method.getName().equals("teleport")) {
          synchronous.incrementAndGet();
        }
        return false;
      });
    User user = (User) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> player);
    List<String> messages = new ArrayList<>();
    PacketLogging log = new PacketLogging() {
      @Override public void logSystemMessage(User target, Supplier<String> message) {
        messages.add(message.get());
      }
    };
    teleport.invoke(null, user, new Location(null, 0, 64, 0), log);
    assertEquals(0, synchronous.get());
    assertTrue(messages.isEmpty());
    result.complete(false);
    assertEquals(List.of("TELEPORT ACTION RESULT source=DESYNC_WATCHDOG accepted=false"), messages);
  }

  @Test
  void blockUpdateSkipsUnknownTerrainWithoutConsultingTheRegion() {
    World world = inaccessibleWorld();
    assertFalse(userIn(world).sendBlockUpdate(new Location(world, -17, 72, 32)));
  }

  @Test
  void blockUpdateRejectsOtherWorldsBeforeReadingTerrain() {
    assertFalse(userIn(inaccessibleWorld()).sendBlockUpdate(new Location(inaccessibleWorld(), -17, 72, 32)));
  }

  private World inaccessibleWorld() {
    return (World) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{World.class},
      (proxy, method, args) -> {
        throw new AssertionError(method);
      });
  }

  private User userIn(World world) {
    var terrain = de.jpx3.intave.world.World.create();
    var player = (Player) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Player.class},
      (proxy, method, args) -> {
        assertEquals("getWorld", method.getName());
        return world;
      });
    return (User) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "player" -> player;
        case "world" -> terrain;
        default -> InvocationHandler.invokeDefault(proxy, method, args);
      });
  }
}

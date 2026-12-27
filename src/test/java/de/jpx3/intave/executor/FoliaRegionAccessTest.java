package de.jpx3.intave.executor;

import de.jpx3.intave.executor.task.Tasks;
import de.jpx3.intave.module.dispatch.DesyncWatchdog;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.packet.injection.Binding;
import de.jpx3.intave.user.User;
import de.jpx3.intave.version.ServerProtocolVersion;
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

import static de.jpx3.intave.version.ProtocolVersions.VER_1_21;
import static de.jpx3.intave.version.ProtocolVersions.VER_1_21_4;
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
  void blockUpdateChecksTargetOwnershipBeforeAnyChunkAccess() throws Exception {
    assertChunkReads(false, VER_1_21_4, 0);
    assertChunkReads(true, VER_1_21_4, 1);
  }

  @Test
  void blockUpdateSkipsChunkAccessForADifferentClientProtocol() throws Exception {
    assertChunkReads(true, VER_1_21, 0);
  }

  private void assertChunkReads(boolean owned, int clientProtocol, int expectedReads) throws Exception {
    var tasks = new ByteBuddy().subclass(Object.class).name(Tasks.class.getName())
      .defineMethod("isFoliaServer", boolean.class, PUBLIC | STATIC).intercept(FixedValue.value(true)).make();
    var bukkit = new ByteBuddy().subclass(Object.class).name(Bukkit.class.getName())
      .defineMethod("isOwnedByCurrentRegion", boolean.class, PUBLIC | STATIC)
      .withParameters(Location.class).intercept(FixedValue.value(owned))
      .defineMethod("isOwnedByCurrentRegion", boolean.class, PUBLIC | STATIC)
      .withParameters(Entity.class).intercept(FixedValue.value(true))
      .defineMethod("isGlobalTickThread", boolean.class, PUBLIC | STATIC).intercept(FixedValue.value(false)).make();
    var server = new ByteBuddy().subclass(Object.class).name(ServerProtocolVersion.class.getName())
      .defineMethod("current", int.class, PUBLIC | STATIC).intercept(FixedValue.value(VER_1_21_4)).make();
    var client = new ByteBuddy().subclass(Object.class).name(Binding.class.getName())
      .defineMethod("protocolVersion", int.class, PUBLIC).intercept(FixedValue.value(clientProtocol)).make();
    Class<?> type = new ByteBuddy().redefine(User.class).make()
      .include(tasks, bukkit, server, client, new ByteBuddy().redefine(Synchronizer.class).make())
      .load(getClass().getClassLoader(), ClassLoadingStrategy.Default.CHILD_FIRST).getLoaded();
    Object binding = type.getMethod("binding").getReturnType().getConstructor().newInstance();
    Object user = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
      if (method.getName().equals("binding")) {
        return binding;
      }
      return InvocationHandler.invokeDefault(proxy, method, args);
    });
    AtomicInteger reads = new AtomicInteger();
    World world = (World) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{World.class},
      (proxy, method, args) -> {
        if (method.getName().equals("isChunkLoaded")) {
          assertArrayEquals(new Object[]{-2, 2}, args);
          reads.incrementAndGet();
        }
        return false;
      });
    Location target = new Location(world, -17, 72, 32);
    assertEquals(false, type.getMethod("sendBlockUpdate", Location.class).invoke(user, target));
    assertEquals(expectedReads, reads.get());
  }
}

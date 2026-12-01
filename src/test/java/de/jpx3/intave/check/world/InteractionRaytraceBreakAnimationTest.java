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

package de.jpx3.intave.check.world;

import de.jpx3.intave.check.MetaCheck;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.module.player.UserLifetimeService;
import de.jpx3.intave.packet.contract.mutable.MutableBlockBreakAnimationPacket;
import de.jpx3.intave.packet.event.PacketEventBus;
import de.jpx3.intave.packet.event.PacketSendEvent;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.test.FakeWorldFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.user.meta.MetadataBundle;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

import java.lang.reflect.Proxy;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static de.jpx3.intave.packet.contract.PacketType.Server.BLOCK_BREAK_ANIMATION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

final class InteractionRaytraceBreakAnimationTest {
  @Test
  void resolvesTheBreakerOnThePacketThreadAcrossWorldChangesAndDisconnects() throws Exception {
    World world = createWorld();
    World otherWorld = createWorld();
    var players = new UserLifetimeService();
    try (var modules = new NativeFeedbackTestSupport();
         var viewer = new Session(players, UUID.randomUUID(), 20, world);
         var breaker = new Session(players, UUID.randomUUID(), 21, world)) {
      var check = (InteractionRaytrace) ReflectionFactory.getReflectionFactory()
        .newConstructorForSerialization(InteractionRaytrace.class, Object.class.getConstructor()).newInstance();
      var metaClass = MetaCheck.class.getDeclaredField("metaClass");
      metaClass.setAccessible(true);
      metaClass.set(check, InteractionRaytrace.InteractionMeta.class);
      modules.linker.linkSubscriptionsIn(check);

      assertEquals(11, viewer.breakProgress(21));
      breaker.interaction.isBreakingBlock = true;
      assertEquals(4, viewer.breakProgress(21));
      assertEquals(4, viewer.breakProgress(999));

      breaker.interaction.isBreakingBlock = false;
      breaker.changeWorld(otherWorld);
      assertEquals(4, viewer.breakProgress(21));
      viewer.changeWorld(otherWorld);
      assertEquals(11, viewer.breakProgress(21));

      try (var reconnected = new Session(players, breaker.player.getUniqueId(), 22, otherWorld)) {
        breaker.close();
        assertEquals(4, viewer.breakProgress(21));
        assertEquals(11, viewer.breakProgress(22));
      }
      assertEquals(4, viewer.breakProgress(22));
    }
  }

  private static World createWorld() {
    UUID id = UUID.randomUUID();
    Thread serverThread = Thread.currentThread();
    return FakeWorldFactory.createWorld((name, args) -> {
      assertSame(serverThread, Thread.currentThread(), "Packet handling accessed a Bukkit world");
      assertEquals("getUID", name);
      return new UUID(id.getMostSignificantBits(), id.getLeastSignificantBits());
    });
  }

  private static final class Session implements AutoCloseable {
    private final UserLifetimeService players;
    private final Player player;
    private final User user;
    private final InteractionRaytrace.InteractionMeta interaction = new InteractionRaytrace.InteractionMeta();
    private World world;

    Session(UserLifetimeService players, UUID id, int entityId, World world) {
      this.players = players;
      this.world = world;
      Thread serverThread = Thread.currentThread();
      player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
        (proxy, method, args) -> {
          assertSame(serverThread, Thread.currentThread(), "Packet handling accessed a Bukkit player");
          return switch (method.getName()) {
            case "getUniqueId" -> id;
            case "getEntityId" -> entityId;
            case "getWorld" -> this.world;
            default -> throw new AssertionError(method);
          };
        });
      var metadata = new MetadataBundle(null, null);
      user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
        (proxy, method, args) -> switch (method.getName()) {
          case "player" -> player;
          case "hasPlayer" -> true;
          case "meta" -> metadata;
          case "checkMetadata" -> interaction;
          case "unregister" -> null;
          default -> throw new AssertionError(method);
        });
      UserRepository.manuallyRegisterUser(player, user);
      players.receiveJoin(new PlayerJoinEvent(player, ""));
    }

    int breakProgress(int source) {
      return CompletableFuture.supplyAsync(() -> {
        MutableBlockBreakAnimationPacket packet = WirePackets.createPlayPacket(BLOCK_BREAK_ANIMATION, 777);
        packet.setEntityId(source);
        packet.setProgress(4);
        PacketEventBus.dispatch(new PacketSendEvent(user, BLOCK_BREAK_ANIMATION, packet));
        return packet.progress();
      }).join();
    }

    void changeWorld(World destination) {
      World previous = world;
      world = destination;
      players.receiveWorldChange(new PlayerChangedWorldEvent(player, previous));
    }

    @Override
    public void close() {
      players.receiveQuit(new PlayerQuitEvent(player, ""));
    }
  }
}

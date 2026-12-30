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

package de.jpx3.intave.check.movement;

import de.jpx3.intave.check.movement.evaluation.NearbyBlockRefresh;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.user.User;
import de.jpx3.intave.world.World;
import io.netty.channel.DefaultEventLoop;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;

final class NearbyBlockRefreshTest {
  private final List<BlockPosition> changes = new ArrayList<>();
  private final World.Client world = World.create();
  private boolean online = true;

  private NearbyBlockRefresh queuedRefresh() {
    var player = FakePlayerFactory.createPlayer((name, args) -> "isOnline".equals(name) && online);
    User user = (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "player" -> player;
        case "world" -> world;
        case "sendBlockUpdate" -> {
          var position = (BlockPosition) args[0];
          world.confirmedBlockStateIdAt(position.getX(), position.getY(), position.getZ());
          yield changes.add(position);
        }
        default -> throw new AssertionError(method);
      });
    return new NearbyBlockRefresh(user, List.of(new Position(-0.2, 63, 2), new Position(0, 63, 2)));
  }

  @Test
  void delegatesToThePacketWorldForEachPosition() {
    queuedRefresh().run();
    assertEquals(List.of(new BlockPosition(-1, 63, 2), new BlockPosition(0, 63, 2)), changes);
  }

  @Test
  void refreshReadsTerrainOnTheEventLoopAndSkipsStalePositions() throws Exception {
    var loop = new DefaultEventLoop();
    try {
      world.bindToEventLoop(loop);
      var first = queuedRefresh();
      var stale = queuedRefresh();
      first.run();
      loop.submit(world::resetWorldState).get(5, SECONDS);
      stale.run();
      assertEquals(List.of(new BlockPosition(-1, 63, 2), new BlockPosition(0, 63, 2)),
        loop.submit(() -> List.copyOf(changes)).get(5, SECONDS));
    } finally {
      loop.shutdownGracefully(0, 5, SECONDS).sync();
    }
  }

  @Test
  void skipsPlayersWhoChangedDimensionsWhileQueued() {
    var refresh = queuedRefresh();
    world.resetWorldState();
    refresh.run();
    assertTrue(changes.isEmpty());
  }

  @Test
  void skipsPlayersWhoDisconnectedWhileQueued() {
    var refresh = queuedRefresh();
    online = false;
    refresh.run();
    assertTrue(changes.isEmpty());
  }
}

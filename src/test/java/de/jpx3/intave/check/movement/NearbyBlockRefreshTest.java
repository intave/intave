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

import de.jpx3.intave.adapter.MinecraftVersion;
import de.jpx3.intave.check.movement.evaluation.NearbyBlockRefresh;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.test.FakePlayerFactory;
import de.jpx3.intave.test.FakeWorldFactory;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static de.jpx3.intave.adapter.MinecraftVersions.*;
import static org.junit.jupiter.api.Assertions.*;

final class NearbyBlockRefreshTest {
  private final List<Object[]> changes = new ArrayList<>();
  private final BlockData data = (BlockData) Proxy.newProxyInstance(BlockData.class.getClassLoader(),
    new Class<?>[]{BlockData.class}, (proxy, method, args) -> { throw new AssertionError(method); });
  private MinecraftVersion previousVersion;
  private NearbyBlockRefresh refresh;
  private Location loadedLocation;
  private boolean online = true;
  private int reads;

  @BeforeEach
  void setUp() throws Exception {
    var version = MinecraftVersion.class.getDeclaredField("currentVersion");
    version.setAccessible(true);
    previousVersion = (MinecraftVersion) version.get(null);
    MinecraftVersion.setCurrent(VER26_3);
    var block = (Block) Proxy.newProxyInstance(Block.class.getClassLoader(), new Class<?>[]{Block.class},
      (proxy, method, args) -> switch (method.getName()) {
        case "getBlockData" -> data;
        case "getType" -> Material.LEGACY_STONE;
        case "getData" -> (byte) 3;
        default -> throw new AssertionError(method);
      });
    var world = FakeWorldFactory.createWorld((name, args) -> switch (name) {
      case "isChunkLoaded" -> (int) args[0] == 0 && (int) args[1] == 0;
      case "getBlockAt" -> {
        reads++;
        assertArrayEquals(new Object[]{0, 63, 2}, args);
        yield block;
      }
      default -> null;
    });
    loadedLocation = new Location(world, 0, 63, 2);
    var player = FakePlayerFactory.createPlayer((name, args) -> switch (name) {
      case "isOnline" -> online;
      case "getWorld" -> world;
      case "sendBlockChange" -> changes.add(args);
      default -> null;
    });
    refresh = new NearbyBlockRefresh(player, List.of(new Position(-1, 63, 2), new Position(0, 63, 2)));
  }

  @AfterEach
  void tearDown() {
    MinecraftVersion.setCurrent(previousVersion);
  }

  @Test
  void sendsTheLiveBlockDataOnlyForLoadedChunks() {
    refresh.run();
    assertEquals(1, reads);
    assertEquals(1, changes.size());
    var change = changes.getFirst();
    assertEquals(loadedLocation, change[0]);
    assertSame(data, change[1]);
  }

  @Test
  void legacyBukkitReceivesMaterialAndMetadata() {
    MinecraftVersion.setCurrent(VER1_12_0);
    refresh.run();
    assertEquals(1, changes.size());
    var change = changes.getFirst();
    assertSame(Material.LEGACY_STONE, change[1]);
    assertEquals((byte) 3, change[2]);
  }

  @Test
  void skipsPlayersWhoDisconnectedWhileQueued() {
    online = false;
    refresh.run();
    assertEquals(0, reads);
    assertTrue(changes.isEmpty());
  }
}
